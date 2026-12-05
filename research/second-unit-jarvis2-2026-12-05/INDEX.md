# Second unit: 2026 onn 4K Pro (`jarvis2`) as coffey's test unit — 2026-12-05

The maintainer bought a retail 2026 onn 4K Pro, coffey's same-silicon sibling (S905X5M, same GKI kernel string, same
AVB TEE app). It becomes the **test unit**: anything risky or one-way runs on it first, and coffey only after the Pro's
result is recorded.

| File | Content |
|---|---|
| [`PLAN.md`](PLAN.md) | Phases 0–5: update-safe first boot, read-only identity gate, stock experiments (TEE read, temp-root sweep + kernel hash, `systemcontrol` audit), one-way experiments (C25 unlock, persistent root, optional relock), and how each result feeds coffey |

Results land here as `RESULTS-<date>.md`, graded. Pro evidence is donor evidence for coffey (never P for coffey).
