#!/usr/bin/env python3
"""Reliability sweep: run one per-boot attempt over and over, on one or more units, and log every outcome.

The method is in method/reliability-sweeps.md. In short: a probabilistic exploit (a kernel race, a temp-root
tool) is measured by repeating it many times, telling success from "nothing happened" from "the box rebooted",
and stopping the moment anything looks like a persistent change.

This harness contains no exploit logic. It runs YOUR attempt command on the PC, and it only ever sends
read-only adb commands itself (getprop, cat boot_id/uptime/thermal), plus `adb reboot` if --reboot-between.

usage:
  python -I tools/sweep.py --serial SERIAL [--serial SERIAL2 ...] \
      --attempt "onndemand --target {serial}" --success "ssh -p 2222 root@127.0.0.1 id -u | grep -qx 0" \
      --expect-fingerprint onn/coffey/coffey:14/URO4.260304.092/16202347:user/release-keys \
      --out C:/onn-sweeps/ghostlock-run1 [--max-attempts 200] [--max-hours 24] [--reboot-between]
  python -I tools/sweep.py --summarize C:/onn-sweeps/ghostlock-run1/attempts.jsonl

{serial} in --attempt/--success is replaced per unit. Each command runs with a timeout (--attempt-timeout,
--success-timeout). The log goes to <out>/attempts.jsonl (outside the repo; *.jsonl is git-ignored). Serials are
never written to the log, only a unit index.

Outcome per attempt:
  success     --success exited 0
  no-effect   unit alive on the same boot, --success failed
  rebooted    boot_id changed (crash / panic / watchdog), unit came back
  lost        unit did not come back within --return-timeout  -> that unit stops
Stop rules (per unit): fingerprint, verified-boot state or flash.locked differs from the first check (an OTA or a
persistent change: never sweep through that); a lost unit; --max-attempts / --max-hours; success unless
--keep-going. Thermal: waits while the hottest zone is above --max-temp-c.
"""
import argparse
import json
import math
import os
import shlex
import subprocess
import sys
import threading
import time
from datetime import datetime, timezone

WATCH_PROPS = ("ro.build.fingerprint", "ro.boot.verifiedbootstate", "ro.boot.flash.locked")
LOCK = threading.Lock()


def now():
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


class Unit:
    def __init__(self, adb, serial, index):
        self.adb, self.serial, self.index = adb, serial, index

    def sh(self, cmd, timeout=15):
        try:
            r = subprocess.run([self.adb, "-s", self.serial, "shell", cmd], capture_output=True, text=True,
                               timeout=timeout)
            return r.stdout.strip() if r.returncode == 0 else None
        except (subprocess.TimeoutExpired, OSError):
            return None

    def state(self):
        """Read-only snapshot, or None if the unit isn't answering or hasn't finished booting."""
        if self.sh("getprop sys.boot_completed") != "1":
            return None
        snap = {p: self.sh(f"getprop {p}") for p in WATCH_PROPS}
        snap["boot_id"] = self.sh("cat /proc/sys/kernel/random/boot_id")
        up = self.sh("cat /proc/uptime")
        snap["uptime_s"] = float(up.split()[0]) if up else None
        temps = self.sh("cat /sys/class/thermal/thermal_zone*/temp 2>/dev/null")
        vals = [int(t) for t in (temps or "").split() if t.lstrip("-").isdigit()]
        snap["temp_c"] = round(max(vals) / 1000, 1) if vals else None
        return snap

    def wait_back(self, timeout_s):
        end = time.time() + timeout_s
        while time.time() < end:
            s = self.state()
            if s and s.get("boot_id"):
                return s
            time.sleep(5)
        return None


def run_cmd(template, serial, timeout):
    cmd = template.replace("{serial}", serial)
    t0 = time.time()
    try:
        r = subprocess.run(cmd, shell=True, capture_output=True, text=True, timeout=timeout)
        return r.returncode, round(time.time() - t0, 1)
    except subprocess.TimeoutExpired:
        return "timeout", round(time.time() - t0, 1)


def log(path, rec):
    with LOCK:
        with open(path, "a", encoding="utf-8") as f:
            f.write(json.dumps(rec) + "\n")


def say(unit, msg):
    with LOCK:
        print(f"[{now()}] unit{unit.index}: {msg}", flush=True)


def sweep_unit(unit, a, logpath, deadline):
    base = unit.wait_back(a.return_timeout)
    if not base:
        say(unit, "not reachable / not booted; skipping")
        return
    if a.expect_fingerprint and base["ro.build.fingerprint"] != a.expect_fingerprint:
        say(unit, f"fingerprint {base['ro.build.fingerprint']!r} != expected; refusing to sweep")
        log(logpath, {"t": now(), "unit": unit.index, "event": "refused", "reason": "fingerprint",
                      "fingerprint": base["ro.build.fingerprint"]})
        return
    log(logpath, {"t": now(), "unit": unit.index, "event": "start",
                  **{k: base[k] for k in WATCH_PROPS}})
    say(unit, f"baseline {base['ro.build.fingerprint']} vbs={base['ro.boot.verifiedbootstate']} "
              f"locked={base['ro.boot.flash.locked']}")
    n = 0
    while n < a.max_attempts and time.time() < deadline:
        before = unit.wait_back(a.return_timeout)
        if not before:
            log(logpath, {"t": now(), "unit": unit.index, "event": "stop", "reason": "lost-before-attempt"})
            say(unit, "lost before attempt; stopping")
            return
        changed = [p for p in WATCH_PROPS if before[p] != base[p]]
        if changed:
            log(logpath, {"t": now(), "unit": unit.index, "event": "stop", "reason": "state-changed",
                          "changed": {p: [base[p], before[p]] for p in changed}})
            say(unit, f"STOP: {', '.join(changed)} changed; investigate before anything else")
            return
        while before["temp_c"] is not None and before["temp_c"] > a.max_temp_c:
            say(unit, f"{before['temp_c']} C > {a.max_temp_c} C; cooling")
            time.sleep(60)
            before = unit.wait_back(a.return_timeout) or before
        n += 1
        t_start = now()
        rc, dur = run_cmd(a.attempt, unit.serial, a.attempt_timeout)
        time.sleep(a.settle)
        after = unit.state()
        ok_rc = None
        if after and after["boot_id"] == before["boot_id"]:
            ok_rc, _ = run_cmd(a.success, unit.serial, a.success_timeout) if a.success else (None, 0)
            outcome = "success" if ok_rc == 0 else "no-effect"
        else:
            after = unit.wait_back(a.return_timeout)
            outcome = "rebooted" if after else "lost"
        rec = {"t": t_start, "unit": unit.index, "event": "attempt", "n": n, "outcome": outcome,
               "attempt_rc": rc, "attempt_s": dur, "uptime_before_s": before["uptime_s"],
               "temp_before_c": before["temp_c"]}
        log(logpath, rec)
        say(unit, f"#{n} {outcome} ({dur}s)")
        if outcome == "lost":
            log(logpath, {"t": now(), "unit": unit.index, "event": "stop", "reason": "lost"})
            say(unit, "did not come back; stopping (check it by hand)")
            return
        if outcome == "success":
            if not a.keep_going:
                log(logpath, {"t": now(), "unit": unit.index, "event": "stop", "reason": "success"})
                return
            if a.reboot_between:
                subprocess.run([unit.adb, "-s", unit.serial, "reboot"], capture_output=True, timeout=30)
                time.sleep(20)
        time.sleep(a.cooldown)
    log(logpath, {"t": now(), "unit": unit.index, "event": "stop", "reason": "limit"})


def wilson(k, n, z=1.96):
    if n == 0:
        return (0.0, 1.0)
    p = k / n
    d = 1 + z * z / n
    c = (p + z * z / (2 * n)) / d
    h = z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n)) / d
    return (max(0.0, c - h), min(1.0, c + h))


def summarize(path):
    att = [json.loads(l) for l in open(path, encoding="utf-8") if '"event": "attempt"' in l]
    stops = [json.loads(l) for l in open(path, encoding="utf-8")
             if '"event": "stop"' in l or '"event": "refused"' in l]
    n = len(att)
    by = {}
    for r in att:
        by[r["outcome"]] = by.get(r["outcome"], 0) + 1
    k = by.get("success", 0)
    lo, hi = wilson(k, n)
    secs = sum(r["attempt_s"] for r in att)
    print(f"attempts: {n} across {len({r['unit'] for r in att})} unit(s)")
    print("outcomes: " + ", ".join(f"{o} {c}" for o, c in sorted(by.items())))
    print(f"success rate: {k}/{n} = {k / n:.1%} (95% Wilson {lo:.1%}-{hi:.1%})" if n else "no attempts")
    if n and k == 0:
        print(f"zero successes: 95% upper bound ~ {min(1, 3 / n):.1%} (rule of three)")
    if n:
        print(f"mean attempt time: {secs / n:.1f}s; expected attempts per success: "
              f"{(n / k):.0f}" if k else f"mean attempt time: {secs / n:.1f}s")
    print("stops: " + ", ".join(f"unit{s['unit']}={'refused-' if s['event'] == 'refused' else ''}{s['reason']}" for s in stops))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--summarize", metavar="JSONL")
    ap.add_argument("--serial", action="append", default=[])
    ap.add_argument("--attempt")
    ap.add_argument("--success")
    ap.add_argument("--expect-fingerprint")
    ap.add_argument("--out")
    ap.add_argument("--adb", default="adb")
    ap.add_argument("--max-attempts", type=int, default=100)
    ap.add_argument("--max-hours", type=float, default=12)
    ap.add_argument("--attempt-timeout", type=int, default=300)
    ap.add_argument("--success-timeout", type=int, default=30)
    ap.add_argument("--return-timeout", type=int, default=300)
    ap.add_argument("--settle", type=int, default=5)
    ap.add_argument("--cooldown", type=int, default=10)
    ap.add_argument("--max-temp-c", type=float, default=75)
    ap.add_argument("--keep-going", action="store_true", help="keep sweeping after a success (rate measurement)")
    ap.add_argument("--reboot-between", action="store_true", help="adb reboot after a success to clear it")
    a = ap.parse_args()
    if a.summarize:
        return summarize(a.summarize)
    if not (a.serial and a.attempt and a.success and a.out):
        ap.error("--serial, --attempt, --success and --out are required for a sweep")
    if not a.expect_fingerprint:
        print("warning: no --expect-fingerprint; the first reading becomes the baseline", file=sys.stderr)
    os.makedirs(a.out, exist_ok=True)
    logpath = os.path.join(a.out, "attempts.jsonl")
    log(logpath, {"t": now(), "event": "sweep", "attempt": a.attempt.replace("{serial}", "<serial>"),
                  "success": a.success.replace("{serial}", "<serial>"), "units": len(a.serial),
                  "argv": [x for x in sys.argv[1:] if not any(ser in x for ser in a.serial)]})
    deadline = time.time() + a.max_hours * 3600
    threads = [threading.Thread(target=sweep_unit, args=(Unit(a.adb, s, i), a, logpath, deadline))
               for i, s in enumerate(a.serial)]
    for t in threads:
        t.start()
    for t in threads:
        t.join()
    summarize(logpath)


if __name__ == "__main__":
    main()
