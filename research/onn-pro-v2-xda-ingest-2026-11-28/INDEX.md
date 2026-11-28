# jarvis2 ("onn 4K Pro V2") XDA artifacts — ingest 2026-11-28

Files from page 12 of the XDA *2024 onn 4K Pro Development Thread*, for the **2026 onn 4K Pro (`jarvis2`)**,
coffey's same-silicon sibling (C19). Documentation only: no blobs committed, nothing run on a device.

| File | Content |
|---|---|
| [`JARVIS2-XDA-ARTIFACTS.md`](JARVIS2-XDA-ARTIFACTS.md) | A1 the Magisk-patched `init_boot` taken apart; A2 the "without DSU" fastboot root guide; A3 the build screenshot (kernel string); A4 the two per-app firewall modules + KsuWebUI; next checks |
| [`SOURCES.md`](SOURCES.md) | Thread link, upstream repos, verbatim field dump |
| [`SHA256SUMS.txt`](SHA256SUMS.txt) | Ledger: the committed script, the off-repo inputs and what was derived from them |
| [`scripts/initboot_inspect.py`](scripts/initboot_inspect.py) | Read-only boot-image-v4 / AVB-footer / ramdisk / Magisk-config inspector |

## Bottom line

- **The patched image is jarvis2's, and matches what's on file** (P on the artifact): build
  `URO3.260203.035.A1/15640252`, SPL 2026-06-01, Magisk 30.7 ARM32. Persistent root there is `init_boot` only.
  The image carries the stock AVB descriptor, so it only boots AVB-unlocked. **Not for coffey.**
- **The "without DSU" guide is a post-unlock shortcut, not a new unlock** (R). It flashes from U-Boot fastboot
  instead of the 2026 project's DSU console, which tells us jarvis2's bootloader fastboot accepts
  `flash init_boot` once unlocked. coffey's bootloader fastboot stays U.
- **New for coffey (R → H): same kernel build.** The screenshot shows jarvis2 on coffey's exact GKI string
  `5.15.196-android14-11-g3d26c188ef7e-ab14657224` (Jan 3 build). If the binaries hash equal, jarvis2 kernel work
  (GhostLock, OnnDemand's jarvis2-derived path) targets coffey's exact kernel. That's check 1 in the artifacts doc.
- **Telemetry side:** NetBlock / Net Switch block per app by UID, which is the one control that would catch the
  DNS-bypassing apps in `findings/coffey-2026-09.md`. Root only, so it's a conditional recommendation.

## What changed in the dashboards
- New confirmed row **C24** (R) in [`../../STATUS.md`](../../STATUS.md) / [`../../progress.json`](../../progress.json).
- [`../root-study.md`](../root-study.md) §D-bis: kernel-identity note. [`../../recommendations.md`](../../recommendations.md): root-only per-app egress blocking.
