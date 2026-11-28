# jarvis2 (2026 onn 4K Pro, "Pro V2") — XDA artifacts, inspected 2026-11-28

> **Donor evidence only.** Every file here is from the **2026 onn 4K Pro (`jarvis2`)**, a sibling of coffey
> (same S905X5M / S7D silicon, C19), not from coffey. Nothing below changes a coffey cell except where it says
> so, and then only to `H`. **Never flash any of these images on coffey:** the image carries jarvis2's build
> fingerprint and AVB descriptor, and coffey is AVB-locked (C21).

Source: page 12 of the XDA thread *2024 onn 4K Pro Development Thread* (`4670272`), relayed by the maintainer
on 2026-11-28. The poster of the files was not captured; the screenshot is credited on the attachment to
**Tukufu52** (2026-11-21). The thread page could not be fetched from the cloud session (XDA bot check), so
provenance is **R**. What's inside each file is **P on the artifact as received** (inspected byte for byte
here). Hashes are in [`SHA256SUMS.txt`](SHA256SUMS.txt), and the bytes stay off-repo.

## A1 — `magisk_patched_init_boot.img` (8 MiB)

Inspected with [`scripts/initboot_inspect.py`](scripts/initboot_inspect.py) (read-only).

| Field | Value | Grade |
|---|---|---|
| Format | Android boot image **v4**, ramdisk only (kernel 0 bytes), lz4-legacy ramdisk | P |
| Build identity (AVB property + `ramdisk/build.prop`) | `onn/jarvis2/jarvis2:14/URO3.260203.035.A1/15640252:user/release-keys`, model "onn 4K Pro Streaming Device", init_boot build date **2026-06-15 01:03:17 UTC**, SPL **2026-06-01** | P |
| Matches the jarvis2 build already on file | yes, the build/incremental/SPL in [`../onn-pro-unlock-ingest-2026-11-12/SOURCES.md`](../onn-pro-unlock-ingest-2026-11-12/SOURCES.md) | P |
| AVB footer | Kept from stock. Hash descriptor for `init_boot`: image_size **1,851,392**, salt `9c36d1cb…d625`, digest `9c909605…9ac2`. Unsigned (algorithm 0) as usual for a hash-chained partition. The footer's `original_image_size` was rewritten to the patched size (1,814,528), so the descriptor no longer matches the content: this image **only boots with AVB unlocked** (orange) | P |
| Stock image fingerprint | Magisk's `.backup/.magisk` records `SHA1=cd52886a85583fa062d76aa94d754238b0f9c94f`, the SHA-1 of the stock jarvis2 init_boot it patched | P |
| Magisk | **30.7**, ARM **32-bit** `magiskinit` + `magisk` (matches jarvis2 `ro.product.cpu.abi` = `armeabi-v7a`) | P |
| Magisk config | `KEEPVERITY=false`, `KEEPFORCEENCRYPT=false`, `RECOVERYMODE=false`, `VENDORBOOT=false`, `PREINITDEVICE=metadata` | P |
| Stock first-stage `init` (from `.backup/init.xz`) | ARM32 ELF, 2,036,752 bytes, SHA-256 `2ca1dfe68078a6b8801f3733824117acbce6b823a1dea42aa54e434d1784539e` | P |
| Other stock ramdisk files | `system/bin/snapuserd_ramdisk` `7fe1c6b2…0a5064`, `system/etc/init/snapuserd.rc` `3a6966f8…c498`, `system/etc/ramdisk/build.prop` `98796a03…af2` | P |

**What it shows:** on jarvis2, persistent root is a Magisk-patched **`init_boot`**. `boot` and `vbmeta` are left
alone, which matches the 2026 project's description (C19).

## A2 — `ONN_Pro_V2_Root_Guide_Without_DSU_Script.txt` (Windows, 72 lines)

A community walkthrough for producing and flashing A1. Graded **R** (not reproduced, author not captured).
- Patches on the device: pushes stock `init_boot.img`, `boot_patch.sh`, `util_functions.sh`, `stub.apk` and the
  ABI-matched `libmagiskboot`/`libmagisk`/`libinit-ld` (from `Magisk-v30.7.apk`) to `/data/local/tmp/magisk`,
  runs `sh boot_patch.sh init_boot.img`, pulls `new-boot.img`. This is the same pattern as the wayne guide
  (see [`../root-study.md`](../root-study.md) §A), because the Magisk app's file picker isn't usable on Google TV.
- Flashes from **bootloader fastboot**: `adb reboot bootloader` → `fastboot flash init_boot …`, with optional
  `init_boot_a`/`init_boot_b`. The 2026 project instead wrote `init_boot_b` through a **single-use DSU root
  console** (C19). The title ("Without DSU") points at that difference.
- **Unstated prerequisite:** the bootloader must already be AVB-unlocked (the 2026 project's `onn26 unlock`).
  A locked jarvis2 would refuse `fastboot flash`. So this is a *post-unlock* convenience, not a new unlock.
- New R data point for jarvis2: once unlocked, its **U-Boot fastboot** reportedly accepts `flash init_boot`.
  coffey's `fastbootd` is lock-gated (C18), and coffey's bootloader fastboot behavior is U (C13).

## A3 — Screenshot "Onn Pro V2 Android TV OS build.png" (Tukufu52, 2026-11-21)

Settings → About on a jarvis2. **R** (a user screenshot, not a property dump). The bytes are not committed,
because the image also shows the unit's Netflix ESN, a per-device identifier.

| Field | jarvis2 (screenshot) | coffey (own artifacts) |
|---|---|---|
| Build | `URO3.260203.035.A1.15640252` | `URO4.260304.011.B1/15051976` (C10); owner unit now `URO4.260304.092/16202347` (C22) |
| SPL | 2026-06-01 | 2026-03-01 (C10); 2026-09-01 on the owner unit (C22) |
| Kernel | **`5.15.196-android14-11-g3d26c188ef7e-ab14657224` #1 Sat Jan 3 21:52:40 UTC 2026** | **identical string** (C11, unchanged after the OTA, C22) |
| Netflix ESN model prefix | `NFANDROID2-PRV-REFPLUSVII4K905X5MG…` (per-unit suffix omitted) | not compared |

**What it adds:** coffey and jarvis2 run the **same GKI kernel build**, not just the same branch. The
version string carries the same commit (`3d26c188ef7e`), Android build number (`ab14657224`) and build
timestamp across three builds on two devices. That is string identity, not a binary hash, so it stays
**R/H** until the maintainer hashes coffey's `Image` against a jarvis2 `boot` image. If the binaries match,
kernel offsets match too, and jarvis2-targeted kernel work (Acheron's GhostLock write-up, §D-bis; the
retargeted jarvis2 path in `OnnDemand-4kplus`, C20) is aimed at **coffey's exact kernel binary**. That makes it
more plausible that OnnDemand reproduces on the owner unit, but it proves nothing until it does. Vendor modules
still differ by device (O3).

## A4 — Root-side network isolation modules (telemetry track)

Shipped alongside the root guide. Both are Magisk/KernelSU modules that block **per-app egress by UID** with
`iptables`/`ip6tables -m owner --uid-owner` on `OUTPUT`. Read at source here (shell only, no binaries).

| | NetBlock v1 (`v1-NetBlock-11-03-2026.zip`) | Net Switch 1.2 (`net-switch-1.2-54-64b5764-release.zip`) |
|---|---|---|
| Author / source | MeowDump (`github.com/MeowDump/NetBlock`, Telegram `@MeowDump`) | Rem01Gaming (`github.com/Rem01Gaming/net-switch`) |
| License | **none shipped** | Apache-2.0 |
| Rule | own `NETBLOCK` chain at the top of `OUTPUT`, **DROP** | inserts **REJECT** directly into `OUTPUT` |
| Persistence | `service.sh` re-applies every 30 s if rules vanish | applied once after `sys.boot_completed`; no watchdog |
| State | `/data/adb/netblock/blocked_uids.txt` (`uid|pkg`) | `/data/adb/net-switch/isolated.json`; CLI `netswitch block|unblock|list` |
| Integrity | `verify.sh` checks a shipped `hash` list (all 10 entries verified OK here) | none |
| Side effects | installer opens `https://t.me/MeowDump` once and drops `/sdcard/meow` as a marker; WebUI loads Google Fonts | WebUI loads two CSS files from `mui.kernelsu.org` |
| UI | KernelSU-style WebUI | WebUI; under Magisk, `action.sh` opens it in KsuWebUI or MMRL |

`KsuWebUI-1.0-34-release.apk` is **`io.github.a13e300.ksuwebui`** (5ec1cff's *KsuWebUIStandalone*), a host app that
gives Magisk users the KernelSU module WebUIs these two modules rely on.

**Relevance to coffey:** none today, since both need root. As a design note for the telemetry track,
UID-based egress blocking is the one control that would catch the **DNS-bypassing** traffic in
[`../../findings/coffey-2026-09.md`](../../findings/coffey-2026-09.md) (the Netflix client resolving through
`8.8.8.8`), because it blocks by app rather than by hostname. Its known gaps:
- traffic before the rules load (NetBlock waits about 10 s after late-start; Net Switch waits for boot-completed);
- shared and system UIDs (blocking `1000` or GMS breaks the box);
- apps that hand requests to GMS or another process.

Recorded in [`../../recommendations.md`](../../recommendations.md) as conditional on root. Not vendored.

## Next discriminating checks (maintainer, offline, own machine)

1. **Kernel binary identity:** hash coffey's GKI `Image` (from the captured `boot` image) against a jarvis2
   `URO3.260203.035.A1` `boot` image if one is obtainable. Equal → A3 moves R→P and the GhostLock/OnnDemand
   kernel lane is literally the same target. Different → the shared string covers different binaries (unlikely
   for GKI) and A3 stays a string match.
2. **First-stage init identity:** hash the `init` inside coffey's captured `init_boot` ramdisk against
   `2ca1dfe6…` (A1). Equal → onn ships one platform first-stage build across the S905X5M line. This is low value
   but cheap.
3. Nothing in this packet is a coffey on-device step. Flashing is out of scope (CLAUDE.md ground rules) and,
   on a locked coffey, would brick-loop or be refused.
