# Second unit plan: a 2026 onn 4K Pro (`jarvis2`) as the test unit for coffey

> The maintainer bought a retail **2026 onn 4K Pro** on 2026-12-05. Per the box: Cortex-A55 quad-core, **Mali-G310 V2**,
> 3 GB / 32 GB, Wi-Fi 6, Gemini, "©2025 Walmart", made in Vietnam. That matches `jarvis2`, coffey's **same-silicon
> sibling** (S905X5M / S7D, C19). jarvis2 runs coffey's exact GKI kernel string (C24) and exposes the same AVB TEE
> trusted app (C19, C21).
>
> **The rule this plan exists for:** anything risky or one-way happens on the Pro **first**, and coffey is touched only
> after the Pro's result is recorded. Pro results are **donor evidence**. They can raise a coffey cell from U/H to a
> stronger H or to R, but coffey cells become **P** only from coffey's own artifacts (CLAUDE.md ground rules). The box
> serial is never committed.
>
> **Updated 2026-12-29** from [`xda-ingest-2026-12-29/`](../xda-ingest-2026-12-29/FINDINGS.md): build gate, update
> handling, and E3, E5–E7.

## What the Pro can answer for coffey

| Question for coffey | Where it's tracked | Pro experiment |
|---|---|---|
| Does the adb-shell TEE write (cmd 3 → 0) unlock, and does the box survive? | C25, vector #3 | **E5** |
| Is the unlock one-way, or can stock images be relocked? | C25 risk #2 | **E7** (optional) |
| Is jarvis2's kernel the *same binary* as coffey's? | C24 check 1, root-study §D-bis | **E2** (temp-root read of `boot`) or from the Pro's OTA |
| How reliable is OnnDemand / GhostLock on this silicon and kernel? | vector #2, `method/reliability-sweeps.md` | **E2** |
| Does `systemcontrol` build shell commands from caller strings? | vector #10 | **E3** (offline scan, then a safe live check) |
| What does root on S905X5M actually expose (env, `misc`, `param`, TEE state)? | Phase B/E, root-study §A | **E6–E7** |

## Phase 0 — before the Pro is ever powered on

1. **Network:** put the Pro on the Wi-Fi that resolves through AdGuard Home (the Flint 2), with forced DNS redirect on
   and outbound TCP/UDP 853 (DoT) blocked.
2. **Block the update hosts** in AGH custom rules. This is the six-domain set from the wayne stick guide (almyz125
   series, root-study credits). Whether it's sufficient for jarvis2 is **H**, so watch the query log:
   ```
   ||gvt1.com^
   ||gvt2.com^
   ||update.googleapis.com^
   ||dl.google.com^
   ||android.googleapis.com^
   ||play.googleapis.com^
   ```
   Confirm from a laptop (`dig +short update.googleapis.com` → null). If they resolve, don't power on.
3. **Use a throwaway Google account** for the Pro. It will be wiped at least once, and it keeps test traffic off the
   maintainer's real account.
4. Keep the **AGH Query Log open** for every Pro session. A green hit on an update host means pull the power.

## Phase 1 — first boot and setup without an update

1. Manual setup with the remote. Join the AGH-backed Wi-Fi and let the update check fail.
2. If sign-in needs it, briefly unblock **only** `android.googleapis.com` and `play.googleapis.com`. Sign in, then
   re-block both straight away. This is the wayne-guide pattern. The four that serve payloads stay blocked
   throughout. This is the risky moment: one `wayne` user saw the update try to install at exactly this step.
   A message about trying to install that flashes a few times and then fails is expected.
3. **Turn off automatic system updates** if Settings offers the toggle (menu names vary by build; AGH blocks are the
   real guard). Developer options → USB debugging / wireless debugging.
4. **Stop rule:** any sign that an update has *started downloading* → pull power and record what was shown. Then check
   the blocks and **factory-reset from recovery before retrying**, because the box remembers the update and won't let
   sign-in finish (`wayne` guide). Entering recovery with the side button is documented for `wayne`; on jarvis2 it's **H**.
5. **Region or VPN message:** a US jarvis2 on build `14605042` was stopped in setup by "Unsupported region" / "VPN
   detected" (R, OpenEnsemble issue #11, no fix posted). Make sure the Pro's traffic doesn't leave through a VPN.

## Phase 2 — read-only identity (gate for everything else)

Over adb, saved to an off-repo file. Only a summary is committed, after `tools/privacy_scan.py`.
```
getprop ro.build.fingerprint        getprop ro.build.version.security_patch
getprop ro.bootloader               getprop ro.boot.slot_suffix
getprop ro.boot.flash.locked        getprop ro.boot.verifiedbootstate
getprop ro.boot.vbmeta.device_state getprop ro.boot.vbmeta.digest
getprop ro.product.cpu.abi          uname -a
getenforce                          ls -lZ /dev/tee0
ls /dev/block/by-name               (names only)
```
**Decision gate:**
- **US** `URO3.260203.035.A1/15640252`, bootloader `01.01.260525.135322`, slot `_a` or `_b` → supported by
  OpenEnsemble's tool (read at `b33fb5c9`, 2026-12-06; re-check before use).
- **Canada/ROW** `URO3.260203.009.A2/15016191`, bootloader `01.01.260304.134947` → also supported there, with results
  reported on slot `_a` only.
- **Any other build** (for example `14605042`) → the tool refuses. Stop after the read-only steps and look for a
  matching full OTA first. If it's `URO4.260304.092/16202347`, the Pro is on the **same build as coffey** (C22) and
  the YOC post (C25), the best case for coffey's decision.
- Fetch the **matching full OTA** for that exact build (OTAChecker), hash-pin it, and keep it off-repo. It's the
  recovery image, the source of a stock `init_boot`, and the place to hash the kernel `Image` for C24.

## Phase 3 — stock, locked experiments (nothing persistent changes)

These mirror coffey's current state, so they come **before** any unlock.
- **E1 — TEE read probe.** Run `kushmint/onn-unlock-probe` read-only (answer **N** at the toggle prompt; never
  `--toggle-test`, see `EXTERNAL-COFFEY-TOOLS-2026-11-19.md`). Expect the same TA and `1` = locked, as on coffey (C21).
- **E2 — temp-root reliability sweep.** `tools/sweep.py` with OnnDemand (or another public GhostLock port) as
  `--attempt`, a real `id -u` → `0` check as `--success`, and `--expect-fingerprint` set from Phase 2. Measure a rate
  (`method/reliability-sweeps.md`). From a temp-root shell, **read** (never write) `boot_<slot>` and hash its kernel
  `Image` against coffey's. Equal → C24's kernel identity moves R → P for the Pro build, and that's real evidence
  for the coffey kernel lane.
- **E3 — `systemcontrol` audit (vector #10).** Run `shellsink_scan.py` on the Pro's `systemcontrol` family (from its
  OTA) and on coffey's. Any lead gets traced offline first. A live check on the Pro is limited to read-only and
  picture-quality methods. That excludes `sysSSMReadNTypes`/`sysSSMWriteNTypes`: a wrong length there crashes the
  root service or writes stored settings (C29). **Never** call boot-env, unify/provision-key or factory-reset
  methods, even on the Pro.

## Phase 4 — one-way experiments on the Pro (maintainer decision, one at a time)

- **E5 — the C25 unlock.** On a supported build, OpenEnsemble's unlock step **is** this experiment: `unlock_once.c`
  sends one cmd 3 with `VALUE_INPUT{a=0}` from an adb shell and never retries or reboots (C27). Use it instead of
  `tee_avb_read.c`, whose source was never posted. Read it, build it, pin it. The `systemcontrol` route (C29) isn't
  needed here and is untested on the US build. Record pre-state (Phase 2 list + E1 read), run the unlock, reboot,
  choose the factory reset in Android Recovery (it isn't automatic on jarvis2), then record
  post-state: `flash.locked`, `verifiedbootstate`, `vbmeta.device_state`, E1 read, and whether `fastbootd` answers
  `fastboot getvar unlocked`. Outcomes to log: accepted / refused, honored / ignored at boot, boots / doesn't.
  - If E5 is refused or ignored, there is no separate OpenEnsemble route to fall back on, because it's the same call.
    Stop and record it: that would contradict C27 and weigh directly on coffey.
  - **Don't write any partition until the post-state shows `flash.locked=0` and orange.** A jarvis2 was reported bricked
    with the lock still on, possibly from a patched `init_boot` written too early (R, OpenEnsemble issue #1).
- **E6 — persistent root.** Magisk-patch the Pro's **own** stock `init_boot` (from its OTA) and flash it via
  `fastbootd` to the active slot only (C24's no-DSU guide / OpenEnsemble). Keep the stock image beside it.
  OpenEnsemble's network route builds a temporary system image and accepts only `erofs-utils` **1.7.1**.
- **E7 — with persistent root, read-only first:** env (`ubootenv`), `misc`, `param`, the TEE lock read, and what
  `systemcontrol` exposes to root. **Optional and risky:** a relock test (stock `init_boot` restored, then cmd 3 → 1,
  reboot). That answers C25 risk #2. Do it only once everything else is captured, since a failed relock can cost
  the Pro. A YOC `relock_once.c` is public (JacksonNorrisPreston), but its README calls it untested.

## Phase 5 — feeding results back

| Pro result | coffey effect |
|---|---|
| E1 matches coffey's read | TEE parity across both S905X5M units; C25 premise strengthened |
| E2 kernel `Image` hash = coffey's | C24 kernel identity: R → P for that pair; GhostLock/OnnDemand rates on the Pro become a strong predictor for coffey |
| E2 success rate *r* (± interval) | the expected effort for a coffey sweep; still measured separately on coffey |
| E3 clean on both | vector #10 → bounded dead end |
| `libpqcontrol.so` hash equals coffey's | the C29 flaw transfers by identity; otherwise vector #12 needs coffey's own disassembly |
| E5 unlock works, Pro boots orange, fastbootd ungated | coffey's unlock estimate (2026-11-28: ~65–75%) rises substantially. Still **H** for coffey until coffey is done. OpenEnsemble already reports this on jarvis2 (C27, **R**); the maintainer's own run would confirm it first-hand |
| E5 refused / ignored / no boot | stop: coffey's C25 decision gets the Pro's failure mode as its main risk evidence |
| E7 relock works with stock images | C25 risk #2 ("one-way") downgraded for S905X5M (donor) |

Each experiment gets a dated, graded entry in this folder (`RESULTS-<date>.md`) and a STATUS/progress update.
Captures, logs and the OTA stay off-repo and hash-pinned.
