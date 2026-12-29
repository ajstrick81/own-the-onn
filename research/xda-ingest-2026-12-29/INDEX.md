# XDA and GitHub ingest — 2026-12-29

Three saved XDA pages from the maintainer (YOC thread page 29, `wayne` setup guide page 2, the new jarvis2 "simple"
unlock thread), plus the public repositories and issues they lead to. Documentation only: nothing was run on a device,
and no third-party code or binary is committed.

| File | Content |
|---|---|
| [`FINDINGS.md`](FINDINGS.md) | F1 the shell unlock on siblings, including coffey's chip; F2 other coffey units reading the lock; F3 the `systemcontrol` overflow used on jarvis2 and what it means for coffey; F4 setup and failure lessons for the Pro; the offline check for F3 |
| [`SOURCES.md`](SOURCES.md) | Every page, repo and issue read, with commit pins and what was looked for and not found |
| [`SHA256SUMS.txt`](SHA256SUMS.txt) | Ledger of the off-repo inputs (saved pages, donor source files) |

## Bottom line

- **The unlock call coffey exposes has already worked on coffey's chip (R).** OpenEnsemble's jarvis2 tool uses the same
  adb-shell call as the YOC report: same trusted app, command 3, value 0. This corrects our 2026-11-12 note that the
  2026 transport was unnamed.
- **Nobody has publicly reported trying the write on a coffey.** Three coffey units now read "locked", one of them on
  the original build `15051976`. coffey's write side stays **H**.
- **A second way to the same trusted app exists on jarvis2 (R):** an app with no permissions overflows the root
  `systemcontrol` service. coffey has the same reachable service and a byte-identical interface library (**P**). Whether
  its `libpqcontrol.so` has the flaw is **H**, and one offline check answers it (vector #12).
- **For the Pro:** use OpenEnsemble's tool for the unlock step, confirm the unlock before writing any partition, and
  factory-reset before retrying if an update starts downloading.

## What changed in the dashboards
- New rows **C27**, **C28**, **C29** and vector **#12** in [`../../STATUS.md`](../../STATUS.md) /
  [`../../progress.json`](../../progress.json); C25/C26 post numbers and author corrected; vectors #3, #10 and #11 updated.
- [`../second-unit-jarvis2-2026-12-05/PLAN.md`](../second-unit-jarvis2-2026-12-05/PLAN.md): build gate, update
  handling, E3, E5–E7.
- Dated corrections in [`YOC-TEE-AVB-UNLOCK-REPORT-2026-11-25.md`](../onn-pro-unlock-ingest-2026-11-12/YOC-TEE-AVB-UNLOCK-REPORT-2026-11-25.md),
  [`COFFEY-UNLOCK-PRECHECKS-2026-12-04.md`](../onn-pro-unlock-ingest-2026-11-12/COFFEY-UNLOCK-PRECHECKS-2026-12-04.md) and
  [`ONN-PRO-UNLOCK-MECHANISM.md`](../onn-pro-unlock-ingest-2026-11-12/ONN-PRO-UNLOCK-MECHANISM.md).
