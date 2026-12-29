# Sources — XDA and GitHub ingest, 2026-12-29

All read on 2026-12-29. Repositories were read at the pinned commit; none is vendored here.

## XDA (pages saved by the maintainer; not fetchable from the cloud session)

| Page | Posts used |
|---|---|
| [YOC thread 4610749, page 29](https://xdaforums.com/t/guides-2023-walmart-onn-google-tv-4k-yoc.4610749/page-29) | #561–568. Used: post-90797269 (p0werpl), post-90832805 (Tecttect1245, the C25 report), post-90833059 (firejackson), post-90844223 (SpinelSun), post-90870497 (b3pio), post-90880522 (EmmetIsCool) |
| [wayne setup guide 4794193, page 2](https://xdaforums.com/t/guide-walmart-onn-4k-streaming-stick-2026-google-tv-wayne-rtd1325-setup-without-forced-ota-update.4794193/page-2) | The guide text (almyz125) and #21–28: hp420, p0werpl, Duuurty Dan, b3pio |
| jarvis2 "simple" unlock thread, 4813680 | #1–5: tlsnine, firejackson |

**Post numbers.** On the page saved 2026-12-29 the C25 report is **#564** and the reply with the tool link is **#565**.
We had recorded #565 and #566. The `post-…` IDs above don't change, so use those.

## Repositories

| Repository | Commit | License | Used for |
|---|---|---|---|
| [openensemble/onn-4k-pro-2026-unlock-root](https://github.com/openensemble/onn-4k-pro-2026-unlock-root) | `b33fb5c98b84c4aa7b7043369b00de1880cfed59` | no license file | F1, F4: `native/unlock_once.c`, `docs/RESULTS.md`, `docs/ROW.md`, `docs/RECOVERY.md`, `evidence/VALIDATION.json`; issues #1, #11 |
| [tlsnine/ONN-4K-Pro-Simple](https://github.com/tlsnine/ONN-4K-Pro-Simple) | `11fa93398067c1f19cc489a7997dbb735fba50e9` | MIT | F3: README, `docs/RUNBOOK.md`, `poc/evidence/` |
| [firejackson1/onn-14-oneclick-unlock-root](https://github.com/firejackson1/onn-14-oneclick-unlock-root) | `6e59acddf7693e0aa2e9b1b95af07d0a88ffc7fc` | no license file | F1, F2: README, `assets/profiles.json`; issues #2, #4 |
| [firejackson1/yoc-14-root-unlock](https://github.com/firejackson1/yoc-14-root-unlock) | `869eb9318d71233bbf273c6d8adb4d2634c1c506` | no license file | F1: `diff` against OpenEnsemble's `unlock_once.c` |
| [JacksonNorrisPreston/onn-4k-yoc-root](https://github.com/JacksonNorrisPreston/onn-4k-yoc-root) | `ab14b1b1fbe7df4bb6bda3263c9ea39fef31290d` | MIT | F1: README, `relock_once.c` |
| [kushmint/onn-unlock-probe](https://github.com/kushmint/onn-unlock-probe) | `91928288038288d063bcd47065b02a5edea9c572` | no license file | F2: issue #1 |
| [chaitan3/ghostlock-coffey](https://github.com/chaitan3/ghostlock-coffey) | `77736662f37cbffd192d9c44fc7b91b993666194` | no license file | bundled by OneClick |
| BeeZaa7/Onn-4k-Plus-Root | `2832c37edb81f0feb4f41cdca5f0b6953ed772d3` | no license file | F2: fastboot commands only |
| [tokenbleed/ghostlock-tv](https://github.com/tokenbleed/ghostlock-tv) | `9aa8cf83c5c702de8472dcbee2d22a036e607a02` | no license file | linked from the YOC thread |
| [bgondell/onn-update-blocker](https://github.com/bgondell/onn-update-blocker) | `cd599710b49bd223f94ec4b24abbfa4ad30bc98d` | MIT | F4: linked from the YOC thread |
| Amlogic-Lineage `android_vendor_amlogic_common_frameworks` (donor) | `9f87fb04e81e4d5577bea584aa098d42b06f16ab` | — | F3: four files, hashes in the ledger |

## Looked for and not found

Within the pages, repositories and issues above, and no further: a coffey command-3 write, a coffey unlock, a coffey
brick, a relock on any onn model, and a published hash for jarvis2's `systemcontrol` or `libpqcontrol.so`.
