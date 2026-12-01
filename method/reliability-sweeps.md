# Reliability sweeps: high-frequency retries over a sustained period

Some root routes are **probabilistic**: a kernel race (GhostLock / CVE-2026-43499, present in coffey's kernel,
R4) or a temp-root tool built on one (OnnDemand, C20) can fail most of the time and often take the box down when
it fails. You don't learn whether such a route works on coffey from one try, or from five. You learn it by
running it **many times, the same way, logging every outcome**.

That's what **Amodal** did for the first Vega OS root ([OpenVega](https://github.com/RealAmodal/OpenVega), [XDA thread](https://xdaforums.com/t/root-openvega-persistent-root-for-vega-os-fire-tv-sticks-4k-select.4810626/)): a 1–5% exploit, twelve Fire TV sticks running sweeps 24/7, and
a root about every 90 minutes ([`../research/vega-openvega-comparator-2026-11-30/`](../research/vega-openvega-comparator-2026-11-30/INDEX.md)).
It isn't brute force in the cryptographic sense. Nothing secret is guessed. It turns a rare event into a
measured rate.

**Harness:** [`../tools/sweep.py`](../tools/sweep.py). It holds no exploit logic: it runs your attempt command on the
PC, checks success with your success command, and itself sends only read-only adb commands (plus `adb reboot`
if asked). Runs happen on the maintainer's machine, never from a cloud session (CLAUDE.md ground rules).

## What it's for, and what it must never be used for

| Use it for | Never sweep |
|---|---|
| Per-boot routes that leave nothing behind after a reboot: GhostLock ports, OnnDemand temp root, a vector #10 candidate once it's understood | **Anything that writes persistent state:** the TEE lock-state write (C25, a one-time decision), `systemcontrol` write methods (boot env, unify/provision keys, factory reset), flashing, `setprop persist.*`, env/`misc` writes |
| Measuring a success rate before relying on a route | Random input fuzzing of `systemcontrol` on the owner unit (only on a sacrificial unit, read-only methods, separately approved; see the comparator) |
| Comparing builds (does 16202347 behave like 15051976?) | Breaking cryptography (AVB signatures, secure boot, TEE keys): no number of retries helps |

The harness enforces part of this: it **stops a unit** if `ro.build.fingerprint`, `ro.boot.verifiedbootstate` or
`ro.boot.flash.locked` ever differs from the first reading. That catches an OTA landing mid-sweep, or an attempt
that changed persistent state.

## Before a sweep

1. **Freeze the build.** Turn off automatic system updates, and consider blocking Google's OTA download hosts in
   AdGuard Home for the duration (the repo has no curated OTA list yet). An OTA mid-sweep can close the hole and
   invalidate the numbers. Note the build: `adb shell getprop ro.build.fingerprint` → pass it as `--expect-fingerprint`.
2. **Get the tool from source and pin it.** Record the repo commit and the hash of what you run (as with C21).
   OnnDemand was tested by its author on `15051976`. The owner unit is on `16202347` (C22) with the **same kernel
   string**, so the kernel race should be the same, but userspace offsets may not be. The sweep is how we find out.
3. **Write a success check that proves root**, not just that the tool said so. For example, the root shell
   answers `id -u` with `0`. The success command must exit 0 only on real root.
4. **Keep telemetry captures off** during sweeps. Crash/reboot loops pollute the window data (method §2 runs on
   clean boots only).
5. **Ventilation.** Repeated reboots and exploit spinning heat the box. The harness pauses above `--max-temp-c`
   (default 75 °C, the hottest thermal zone).

## Running one

```bash
# One unit, stop at the first real root
python -I tools/sweep.py --serial <adb-serial> \
  --attempt "onndemand --target {serial}" \
  --success "ssh -p <port> root@127.0.0.1 id -u | grep -qx 0" \
  --expect-fingerprint "onn/coffey/coffey:14/URO4.260304.092/16202347:user/release-keys" \
  --out <folder-outside-repo>/sweep-onndemand-16202347

# Rate measurement: keep going after each success, reboot to clear it, cap the run
python -I tools/sweep.py ... --keep-going --reboot-between --max-attempts 200 --max-hours 24

# Several units in parallel (the 12-stick idea): repeat --serial; each unit gets its own loop
python -I tools/sweep.py --serial <s1> --serial <s2> --serial <s3> ...

# Summarize a finished (or interrupted) run
python -I tools/sweep.py --summarize <out>/attempts.jsonl
```

`{serial}` is substituted per unit. On Windows, run from Git Bash or WSL so shell pipes like `| grep` work in
`--success`, or point `--success` at a small script.

## Reading the results

Each attempt is logged as one of:
- **success** — the success command exited 0;
- **no-effect** — the unit is alive on the same boot and isn't rooted;
- **rebooted** — `boot_id` changed (a crash, panic or watchdog), and the unit came back;
- **lost** — it didn't come back within `--return-timeout`. That unit stops so you can check it by hand.

The summary gives the success rate with a 95% Wilson interval, the outcome mix, mean attempt time and expected
attempts per success.
- **How many tries count as "doesn't work"?** With zero successes in *n* attempts, the 95% upper bound on the
  rate is about **3/n** (rule of three). 100 clean misses → under ~3%. 300 → under ~1%. Pick *n* to match the rate
  you'd still care about.
- **A high `rebooted` share** means the race is being hit but not won. Tuning the timing or a newer tool version is
  worth more than raw volume.
- **More units scale linearly.** Twelve units at one attempt per ~5 minutes is ~144 attempts an hour.

## What goes in the repo

- `attempts.jsonl` stays outside the repo (`*.jsonl` is git-ignored). Serials are never written to it, only a
  unit index.
- Commit the **summary** as a dated result, graded: a measured rate on the owner unit is **P** for that build and
  tool version. Record the tool commit and hash, the build fingerprint, the attempt count, the outcome mix and the
  interval. Run `python tools/privacy_scan.py` first.
- A unit that hits a stop rule is a finding in itself. Write down what changed before doing anything else to it.
