# YOC "I UNLOCK THE FASTBOOT" report (2026-11-25) — review against coffey

> A first-hand report (**R**, one unit, binary not seen) of an AVB unlock done **from an adb shell** on the
> 2023 onn 4K Streaming Box (`YOC`, Amlogic **S905Y4**). It goes through the same TEE trusted app coffey exposes
> (C21), on the **exact build** the owner unit now runs (C22). Reviewed 2026-11-28. Nothing was run on a device.
>
> **Corrected 2026-12-29** ([`xda-ingest-2026-12-29/`](../xda-ingest-2026-12-29/FINDINGS.md)): the author is
> **Tecttect1245** and the stable link is `post-90832805`, shown as **#564** on the saved page. The same call is now
> reported on jarvis2, which has coffey's chip (C27). `/dev/tee0` was already open to the shell on coffey's `15051976`
> (C28), so the "later builds opened it" reading below doesn't hold for coffey.

## The report

XDA *[GUIDES] 2023 Walmart onn Google TV 4K (YOC)*, thread `4610749`,
[page 29](https://xdaforums.com/t/guides-2023-walmart-onn-google-tv-4k-yoc.4610749/page-29), post **#565** (now #564, see the correction above),
Wednesday 2026-11-25 1:39 PM (relayed by the maintainer 2026-11-28; the page couldn't be fetched from the cloud
session, so the author and replies aren't captured). Steps as posted:

```
adb shell settings put global oem_unlock_enabled 1
adb push tee_avb_read /data/local/tmp/ && adb shell chmod 755 /data/local/tmp/tee_avb_read
adb shell /data/local/tmp/tee_avb_read --unlock
adb reboot                                   # "automatic factory reset"
adb shell getprop ro.boot.flash.locked       # expect 0
```

The poster's explanation: the lock state lives in the OP-TEE AVB TA `023f8f1a-292a-432b-8fc4-de8471358067`.
`/dev/tee0` is mode 666, SELinux lets the `shell` domain open a session, and the tool sends **command 3 with
value 0**. In the poster's words: "No exploit, no hardware mod." Build as tested: **`URO4.260304.092.16202347`**,
Android 14. Source `tee_avb_read.c` is referenced (built with `aarch64-linux-android35-clang -static -O2`) but not
attached in the relayed text.

## How it lines up with coffey

| Point | YOC report (R) | coffey (own evidence) | Match |
|---|---|---|---|
| Build | `URO4.260304.092` / `16202347` | owner unit on **`URO4.260304.092/16202347`** (C22) | **identical** (same release train, as `jarvis`↔coffey on 15051976, C19) |
| SoC | S905Y4 | S905X5M / S7D | different (different TEE/BL33 builds likely) |
| AVB TA | `023f8f1a…`, reachable from adb shell | same UUID, built in, `shell` opens a session, `tee_result 0` (C21, **P**) | identical interface |
| Read | (implied) | command 2 → `1` = locked (C21, **P**) | consistent |
| Write | command 3, value 0 → unlocked after reboot + wipe | **never sent** (by design, vector #3) | the open question |
| BL33 honors it | yes on YOC (`ro.boot.flash.locked=0`) | **U** (C13) | — |

**Upstream OP-TEE settles the command numbers (P).** `optee_os` `ta/avb/include/ta_avb.h` at commit
`bb1ac9658831c44b72b24150a1dcd8b670d3a518` defines `TA_AVB_CMD_READ_LOCK_STATE 2` and
`TA_AVB_CMD_WRITE_LOCK_STATE 3`, and the UUID matches. In `ta/avb/entry.c`, `TA_OpenSessionEntryPoint` accepts any
client (it returns `TEE_SUCCESS` unconditionally), and `write_lock_state` checks only the parameter type. Upstream
also states that changing the lock state resets **all rollback indexes to 0**. So C21's "command 2 = lock-state read"
moves from H to **strongly supported**. If onn's built-in TA is the stock Linaro TA (H, consistent with every
observation so far), the **only** guard on the write is who can open `/dev/tee0`, and on 16202347 that includes
an unprivileged adb shell (C21). The 2024 `jarvis` chain needed an EL2 payload to reach this call. A plausible
reading (H, **superseded for coffey 2026-12-29**, C28) is that later `URO4.260304.*` builds opened `/dev/tee0` to the shell, turning the call into a plain
shell command.

## What it means for coffey

- **This is the closest report yet:** same build, same TA, same read result, and a write that worked on a sibling.
  coffey's write side moves from "untested, sibling via EL2" to **"untested, sibling via the exact call coffey
  exposes"**. Grade stays **H** for coffey until the maintainer decides to run it.
- **It's still an AVB unlock, not an alternate-OS path.** Unlocked, coffey's `fastbootd` should ungate (C18), and
  a Magisk-patched copy of coffey's **own** `init_boot` (from the 2026-10-09 OTA capture, hash `bc2112c2…`) becomes
  flashable for persistent root. Hardware secure boot and BL33 stay welded (C13), so no CoreELEC.

## Risks before anyone runs it (maintainer's decision, track §6)

1. **Data wipe.** The poster reports an automatic factory reset on reboot, matching the jarvis2 behavior (C19).
2. **Persistent secure-state change, untested relock.** Upstream's command 3 also takes `1`, but nobody has reported
   relocking an onn. Relocking with any modified boot image would refuse to boot.
3. **coffey's BL33 is opaque (C13).** If Amlogic's "force locked" consistency check (root-study §A) compares the TA
   state with the env `lock` field and halts, recovery means Amlogic USB burning mode with a full coffey factory
   image, which we **don't have** (only the OTA). That's low likelihood given the YOC/jarvis/jarvis2 outcomes, but
   it's the brick path, and the boot chains differ by SoC.
4. **Rollback indexes reset to 0** (upstream behavior). That's harmless for booting, but it is another persistent
   change.
5. **Streaming/DRM (H):** an unlocked, orange-state device fails Play Integrity's device check. Some apps may refuse
   to run or drop to lower-quality streams. This is untested on onn.
6. **Binary provenance:** `tee_avb_read` isn't public in the relayed text. Get the source, read it, build it
   yourself and pin the hash, as with the C21 probe. `kushmint/onn-unlock-probe --toggle-test` is **not** a safe
   substitute (two defects, see `EXTERNAL-COFFEY-TOOLS-2026-11-19.md`).

## Next discriminating checks

> **Run 2026-12-04 (C26):** source obtained and read, the read still returns `1`, and the update freeze is only
> partial. See [`COFFEY-UNLOCK-PRECHECKS-2026-12-04.md`](COFFEY-UNLOCK-PRECHECKS-2026-12-04.md). The write was not sent.

- **Offline / no state change:** obtain `tee_avb_read.c`, confirm it sends exactly command 3 with
  `VALUE_INPUT{a=0}` and nothing else, and pin its hash.
- **Before any write:** the owner unit is on 16202347 with auto-updates on (C22). Freeze updates, since a later build
  could close `/dev/tee0` the way the wayne OTA closed fastboot (root-study §A). Confirm C21's read still returns `1`.
- **The write itself** is a one-way, wipe-inducing maintainer decision. If it's taken, record it as a track-§6 run:
  pre/post `ro.boot.flash.locked`, `ro.boot.verifiedbootstate`, `ro.boot.vbmeta.device_state`, command-2 read,
  and whether `fastboot getvar unlocked` / `fastbootd` respond.
