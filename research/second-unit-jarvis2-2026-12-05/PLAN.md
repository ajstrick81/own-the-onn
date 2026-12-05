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
   throughout.
3. **Turn off automatic system updates** if Settings offers the toggle (menu names vary by build; AGH blocks are the
   real guard). Developer options → USB debugging / wireless debugging.
4. **Stop rule:** any sign of an update downloading → pull power and record what was shown before going further.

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
- Build = `URO3.260203.035.A1/15640252`, bootloader `01.01.260525.135322`, slot `_b` → the Pro is on OpenEnsemble's
  **one supported build** (checked against their page as of 2026-11-11; re-check). The proven path is a fallback for E5.
- Any other build → OpenEnsemble's script refuses (it stops on a mismatch), and E5 is the main route. If it's
  `URO4.260304.092/16202347`, the Pro is on the **same build as coffey** (C22) and the YOC post (C25). That's the best
  case for coffey's decision.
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
  picture-quality methods. **Never** call boot-env, unify/provision-key or factory-reset methods, even on the Pro.

## Phase 4 — one-way experiments on the Pro (maintainer decision, one at a time)

- **E5 — the C25 unlock.** Get `tee_avb_read.c`, read it, build it, pin it, and confirm it sends only cmd 3 with
  `VALUE_INPUT{a=0}`. Record pre-state (Phase 2 list + E1 read), run `--unlock`, reboot (expect a wipe), then record
  post-state: `flash.locked`, `verifiedbootstate`, `vbmeta.device_state`, E1 read, and whether `fastbootd` answers
  `fastboot getvar unlocked`. Outcomes to log: accepted / refused, honored / ignored at boot, boots / doesn't.
  - If E5 is refused or ignored and the build is OpenEnsemble's → their proven path can unlock the Pro instead. That
    keeps E6–E7 possible, but says nothing about C25 for coffey.
- **E6 — persistent root.** Magisk-patch the Pro's **own** stock `init_boot` (from its OTA) and flash it via
  `fastbootd` to the active slot only (C24's no-DSU guide / OpenEnsemble). Keep the stock image beside it.
- **E7 — with persistent root, read-only first:** env (`ubootenv`), `misc`, `param`, the TEE lock read, and what
  `systemcontrol` exposes to root. **Optional and risky:** a relock test (stock `init_boot` restored, then cmd 3 → 1,
  reboot). That answers C25 risk #2. Do it only once everything else is captured, since a failed relock can cost
  the Pro.

## Phase 5 — feeding results back

| Pro result | coffey effect |
|---|---|
| E1 matches coffey's read | TEE parity across both S905X5M units; C25 premise strengthened |
| E2 kernel `Image` hash = coffey's | C24 kernel identity: R → P for that pair; GhostLock/OnnDemand rates on the Pro become a strong predictor for coffey |
| E2 success rate *r* (± interval) | the expected effort for a coffey sweep; still measured separately on coffey |
| E3 clean on both | vector #10 → bounded dead end |
| E5 unlock works, Pro boots orange, fastbootd ungated | coffey's unlock estimate (2026-11-28: ~65–75%) rises substantially. Still **H** for coffey until coffey is done |
| E5 refused / ignored / no boot | stop: coffey's C25 decision gets the Pro's failure mode as its main risk evidence |
| E7 relock works with stock images | C25 risk #2 ("one-way") downgraded for S905X5M (donor) |

Each experiment gets a dated, graded entry in this folder (`RESULTS-<date>.md`) and a STATUS/progress update.
Captures, logs and the OTA stay off-repo and hash-pinned.
