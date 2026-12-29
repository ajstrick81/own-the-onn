# coffey — AVB-unlock pre-checks (2026-12-04)

> The three pre-checks in [`YOC-TEE-AVB-UNLOCK-REPORT-2026-11-25.md`](YOC-TEE-AVB-UNLOCK-REPORT-2026-11-25.md)
> §"Next discriminating checks", run by the maintainer on their own unit over network adb. **No write was sent to
> the AVB trusted app**: command 3 has never been issued on coffey. The unit is still locked/green. Captures are in
> [`evidence/`](evidence/) ([`SHA256SUMS.txt`](evidence/SHA256SUMS.txt)).

## Summary

| Pre-check | Result | Grade |
|---|---|---|
| Lock state still reads locked | Same probe binary as C21 (`999c3b57…`, no args): session opens, command 2 → `1`; `flash.locked=1`, `vbmeta.device_state=locked`, green. Build unchanged (`URO4.260304.092/16202347`, slot `_a`, `ro.bootloader 01.01.260305.112513`, same kernel string); no `su` | **P** |
| `/dev/tee0` still shell-reachable | `crw-rw-rw- system drmrpc u:object_r:drm_device:s0` | **P** |
| Unlock tool source obtained and read | XDA #565 has no source attached (only the compile line). The reply under it (#566) (now #564 and #565; `post-90832805`, `post-90833059`) links `firejackson1/yoc-14-root-unlock`; its `native/unlock_once.c` read at `869eb9318d71233bbf273c6d8adb4d2634c1c506` | **P** (source) / **R** (its results) |
| Automatic updates frozen | **Partial.** `ota_disable_automatic_update` set to `1` (was unset). Disabling GMS's `.update.SystemUpdateService`, `.SystemUpdateGcmTaskService` and `.SystemUpdatePersistentListenerService` from the shell is **refused** on this build (`SecurityException: Shell cannot change component state`), so GMS's updater is still live | **P** (what was and wasn't applied) / **U** (whether the setting alone stops a GMS OTA) |

## The unlock tool, as read

`unlock_once.c` + `unlock_logic.h` (no licence; cited, not vendored):

- Runs only as uid 2000. It checks device, serial prefix, fingerprint prefix, bootloader, slot, `flash.locked=1`,
  green and the current `boot_id` against arguments before opening `/dev/tee0`.
- It needs OP-TEE with the GP capability and opens a public-login session to `023f8f1a-292a-432b-8fc4-de8471358067`.
- The protocol is fixed: read (command 2, `VALUE_OUTPUT`) → write only if the read is `1` (command 3,
  `VALUE_INPUT`, `a=0`) → read again. The transport refuses any other command, parameter type or value.
- **One write, never retried**: an `O_EXCL` marker under `/data/local/tmp/oe26-avb-*` is created and fsynced before
  the write request.
- It never reboots. The 11-scenario logic test asserts that no failure path retries a write.
- As shipped it is **YOC-gated** (`YOC`, `onn/onn_4k_gtv/YOC:`, serial prefix) and exits at the identity check on
  coffey. This is an improvement on `onn-unlock-probe --toggle-test` (EXTERNAL-COFFEY-TOOLS §2): it has no
  relock-on-failure path and no unhandled `SIGALRM` mid-write.

The repo's [`docs/RESULTS.md`](https://github.com/firejackson1/yoc-14-root-unlock/blob/869eb9318d71233bbf273c6d8adb4d2634c1c506/docs/RESULTS.md)
reports (**R**, one YOC unit, recorded on build `15051976`):

- the TEE trace 1 → write → 0;
- after a factory-reset reboot, `flash.locked=0`, `vbmeta.device_state=unlocked`, orange;
- Magisk v30.7 root by patching `boot` (YOC has no `init_boot`) and flashing it through **recovery fastbootd**;
- **the U-Boot fastboot gate still reported `unlocked: no` / `secure: yes` after the TEE unlock.**

That last point carries over as a lead for coffey (H): the TEE unlock may open fastbootd but not bootloader fastboot.

## Local build (maintainer's machine, off-repo, not run)

A coffey copy was prepared in the maintainer's working area so the decision is a single deliberate step, not a build:

- **Source:** upstream files byte-identical to the repo's own `NATIVE_SHA256.json`. `unlock_once.c` differs from
  upstream only in the header comment and the three identity constants (device `coffey`, fingerprint prefix
  `onn/coffey/coffey:`, coffey's serial prefix). Each substitution was required to match exactly once.
- **Build:** NDK r28c (clang 19.0.1), `armv7a-linux-androideabi28`, `-O2 -Wall -Wextra -Werror -fPIE -pie`, ELF32 ARM.
- **Imports:** libc only (`ioctl`, `open`/`openat`, `__system_property_get`, `fsync`, `alarm`, stdio…); no `exec`,
  `system` or reboot.
- **Logic test:** `test_unlock_logic` ran on the device, **11/11 passed**. It uses a scripted fake transport and never
  opens `/dev/tee0`. It was removed after the run.
- **Hashes:** all inputs and outputs are pinned as off-repo entries in [`evidence/SHA256SUMS.txt`](evidence/SHA256SUMS.txt).
  The ported binary is `e7347be5…`, marked **NOT-RUN**.

Per `CLAUDE.md`, the ported source and binary are not committed.

## What is still open before a write (maintainer decision, track §6)

- **Update freeze.** The only reliable remaining lever is network-level: block `gvt1.com`, `gvt2.com` and
  `update.googleapis.com` on the LAN resolver. XDA (YOC thread p.29) reports this stops OTA downloads, but blocking
  `gvt1.com` also breaks Play Store downloads. Until then, assume an OTA can still land.
- **Risks** are unchanged from the YOC report:
  - the device wipes;
  - relocking is untested;
  - coffey's BL33 behaviour is U (C13), and there is no full factory image;
  - rollback indexes reset;
  - Play Integrity / DRM behaviour afterwards is H.
- **coffey-specific (H):**
  - coffey has `init_boot` (C24, jarvis2 pattern), not YOC's `boot`-only layout;
  - the post-unlock flash path is expected to be recovery fastbootd (C18 gate), not U-Boot fastboot.
- **If run, record it as a track-§6 run.** Capture the full JSON trace, and before and after the reboot:
  - `ro.boot.flash.locked`, `ro.boot.verifiedbootstate`, `ro.boot.vbmeta.device_state`;
  - a read-only command-2 read;
  - `fastboot getvar unlocked` / `fastbootd` reachability.

## Undo for what was changed today

`adb shell settings delete global ota_disable_automatic_update`. Nothing else on the device was changed. The probe and
test binaries were removed from `/data/local/tmp`.
