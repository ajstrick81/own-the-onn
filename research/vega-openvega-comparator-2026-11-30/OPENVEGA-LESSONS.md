# OpenVega (Fire TV, Vega OS) — what its root teaches the coffey work

> **Comparator only.** Vega OS is Amazon's Linux-based TV OS (systemd, SMACK), not Android, on different
> silicon from a different vendor. Nothing here is coffey evidence. What carries over is the **shape** of the
> attack and the persistence, and that points at a coffey surface we haven't checked. Reviewed 2026-11-30 from
> the release zip and the XDA thread (PDF) relayed by the maintainer. Nothing was run on a device.

## Source

- XDA [*[ROOT] OpenVega: Persistent root for Vega OS Fire TV Sticks (4K Select)*](https://xdaforums.com/t/root-openvega-persistent-root-for-vega-os-fire-tv-sticks-4k-select.4810626/) by **Amodal**
  (source: [RealAmodal/OpenVega](https://github.com/RealAmodal/OpenVega); he thanks Spiral / [NSSpiral](https://github.com/NSSpiral)), posted about
  2026-11-29 (relative dates in the maintainer's PDF capture of 2026-11-30). Tested on the 4K Select
  (`AFTCA002`); patched by Amazon in firmware **534N** (2026-11-17).
- `OpenVega-0.1.0.zip`, SHA-256 `a8c2b272…6af24`. That matches the hash the author posts, and all 28 files
  match the zip's own `bin/checksums.txt`. The zip contains Python/PowerShell/shell source plus five ARM32
  helper binaries. Hashes are in [`SHA256SUMS.txt`](SHA256SUMS.txt); the bytes are not committed.

## How the root works (read from the release, grade P on the code as shipped)

1. **First foothold: a GPU driver use-after-free, by statistics.** The author reports it was 1–5% reliable per
   attempt and needed a custom VM, then **twelve sticks running 24/7 sweeps**, to land root about every
   90 minutes (thread post #4, **R**).
2. **Then a deterministic logic bug replaced it.** In `bin/openvega/rootchain.py` (`_activate_systemglass_root`):
   - From the Developer Mode shell, create `/tmp/SystemGlassOnDeviceTools/SystemGlass.enable`, an enable gate
     that the developer shell can create itself. That brings up `SystemGlass`, a root diagnostics gRPC
     service on `/tmp/systemglass.sock`.
   - Call `platform.kepler.systemglass.service.SystemGlass/GetTopProcessData` with an **app ID** of
     `ex;<commands>;… &#`. The service pastes the field into a shell command, so the commands run as root.
     It's a classic **command injection in a privileged diagnostics service**.
3. **Persistence without touching anything verified.** `install-persistence-device.sh` drops `env.conf`
   (`LD_PRELOAD=/var/lib/servicergrd/libopenvega-boot.so`) into a **writable** `/var/lib` directory.
   `service-registrar.service` already loads that path with `EnvironmentFile=-…`, so a root service preloads
   the library on every boot. Boot, system and vendor images stay stock, as does the bootloader.
4. **Self-defense after root.**
   - It sets bit 0 of the persistent `idme fos_flags`. That is apparently how "Developer Mode survives factory
     reset" works; the code doesn't say so.
   - It blocks OTA by **masking the updater's systemd units** (`aceotad`, `swupdate`, `rescueOTA`). The thread
     separately suggests network-blocking `softwareupdates.amazon.com` and `*.prod.ota-cloudfront.net`.
   - It bind-mounts its own `/etc/hosts` to null Amazon's remote-config host (`arcus-uswest.amazon.com`). The
     README also names Minerva metrics. Both "could disable root".
   - It keeps networking off each boot until those blocks are back.

## What it means for coffey

| OpenVega element | coffey analog | Where we stand | Next step |
|---|---|---|---|
| Root diagnostics service, gated only by something the low-privilege side controls | **`systemcontrol`**: root, no caller-identity checks, reachable by **third-party apps** via SELinux (Phase F, C15) | Reachability **P**. Whether any method builds a **shell command** from caller strings has **never been checked** | **New vector #10:** run [`scripts/shellsink_scan.py`](scripts/shellsink_scan.py) on the captured `systemcontrol` family (bullet below). Then trace any hit to its HIDL method in a disassembler |
| Command injection via a string field | candidate string-taking methods: `loopMountUnmount`, `updataLogoBmp`, `setBootEnv`, `setProperty`, `writeSysfs`, `StartUpgradeFBC` | **U** | same |
| `EnvironmentFile` on writable storage → `LD_PRELOAD` into a root service | a **root daemon that reads unauthenticated config/code from a writable path**. Phase E's `odm_ext`→`systemcontrol` (`pq.db`) is the closest, but nothing below `init`/`update_engine` can write `odm_ext` | **H, needs runtime root first** | if runtime root lands (GhostLock/OnnDemand, or #10), list root/vendor daemons that read from `/data/vendor`, `/mnt/vendor/param` (`param_tv_file`, writable by `systemcontrol`) |
| `idme fos_flags` (persistent device flags) | Amlogic `ubootenv` / `/misc` (OEM-unlock-allowed = `ubootenv.var.lock`, C18) | known | — |
| OTA closes the hole (534N) | same pattern as wayne's OTA (root-study §A); the owner unit already auto-updated once (C22) | known | keep coffey frozen on `URO4.260304.092/16202347` (C25 pre-checks) |
| Remote config as a kill switch | Google TV remote configuration / Play-delivered updates | telemetry track | treat config fetches as potential kill switches when ranking blocklist entries |

**Captured `systemcontrol` family to scan** (off-repo, pinned in
[`../coffey-ota-capture-2026-10-09/COFFEY-OTA-ARTIFACTS-SHA256SUMS.txt`](../coffey-ota-capture-2026-10-09/COFFEY-OTA-ARTIFACTS-SHA256SUMS.txt)):
`vendor-ex/bin/systemcontrol` (`aec8998d…`), `lib/libsystemcontrolservice.so`, both
`vendor.amlogic.hardware.systemcontrol@1.x.so`, plus the vendor libs it links (`libpqcontrol`, `libfbc`,
`libprovision`, `libmeson_display_adapter_remote`, `libvideotunnel`, `droidvold@1.0`; Phase F §4).

```
python3 -I research/vega-openvega-comparator-2026-11-30/scripts/shellsink_scan.py \
    <vendor-ex>/bin/systemcontrol <vendor-ex>/lib/libsystemcontrolservice.so <vendor-ex>/lib/libpqcontrol.so ...
```

Reading the result:
- **No sink imported anywhere** → bounded dead end for this bug class in `systemcontrol` (record it).
- **Sink + shell-like format string** (e.g. `mount -o loop %s …`) → trace callers to a method. Then check whether the
  string arrives intact from the HIDL call. If it does, this is an OpenVega-class, deterministic root
  candidate, reachable from an app. That's better than any kernel race.

## "Can we brute-force coffey?"

What Amodal "brute-forced" was **reliability**, not a secret. His exploit was a race that failed most of the time
and usually took the stick down with it, so he ran it in parallel on twelve sticks to get more attempts per hour.
For coffey:
- **Feasible: repeating a probabilistic exploit.** If a kernel exploit for GhostLock / CVE-2026-43499 (present in
  coffey's kernel, R4) is a race, running it many times on the owner unit is the same idea. A spare unit or two
  only buys speed. OnnDemand already packages a temporary root for coffey's build (C20); its reliability on the
  owner unit is the number to measure.
- **Feasible, but dangerous on the only unit: fuzzing `systemcontrol`.** Brute-forcing its inputs is how you'd
  find an injection the static scan misses. But the same interface writes boot env, unify/provision keys and
  factory resets (Phase F), so random calls can permanently damage the box. Do the static scan first. If fuzzing
  is ever wanted, restrict it to read-only and picture-quality methods, on a **second, sacrificial** unit, as a
  separately approved track-§6 experiment.
- **Not feasible: brute-forcing signatures or keys.** AVB, the Amlogic secure-boot chain and the TEE are
  cryptographic, and no number of devices changes that. The unlock lane stays C25 (the TEE lock-state write).

## Limits

- The thread is one author's report, and the timeline and reliability numbers are **R**.
- Fire TV's service (SystemGlass) and its bug don't exist on coffey. The analogy is the bug class and the
  persistence pattern, nothing more.
- The scan finds imports and string templates. It can't see a command built without `printf`, or a call made
  through a function pointer, so a clean scan is a strong lead-negative, not proof.
