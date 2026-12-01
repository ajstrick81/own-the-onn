# OpenVega (Fire TV / Vega OS) comparator — 2026-11-30

Amodal's OpenVega roots Amazon's Vega OS Fire TV sticks without a bootloader unlock: a command injection in a
root diagnostics service (SystemGlass), then persistence through an `EnvironmentFile`/`LD_PRELOAD` that a root
service reads from writable storage. Different OS, vendor and silicon, so it's donor evidence only. The bug
*class* points at a coffey surface we hadn't checked.

| File | Content |
|---|---|
| [`OPENVEGA-LESSONS.md`](OPENVEGA-LESSONS.md) | How the root works (from the release code), the coffey analog table, the brute-force question, limits |
| [`scripts/shellsink_scan.py`](scripts/shellsink_scan.py) | Read-only, dependency-free ELF triage: imported command/property sinks + shell-like format strings |
| [`SHA256SUMS.txt`](SHA256SUMS.txt) | Ledger: the committed text and script; the off-repo zip and thread PDF |

## Bottom line

- **New vector #10 (H):** check whether `systemcontrol` builds a **shell command from a caller's string**. It's
  root, has no caller checks, and apps can reach it (Phase F). That check was never done. Run the scanner on the
  already-captured `systemcontrol` family. A hit traced to a method would be a deterministic, app-reachable root.
  A clean result is a bounded negative.
- **Persistence lesson (H, after runtime root):** look for root daemons that read unauthenticated config from
  writable paths. That's root that survives reboots without the TEE unlock (C25).
- **Brute force:** repeating a flaky exploit is feasible (that's what the 12-stick rig did). Fuzzing
  `systemcontrol` needs a sacrificial unit because it can write keys and boot env. Keys and signatures can't be
  brute-forced.

## Credits

- **Amodal** — author of OpenVega: [source on GitHub](https://github.com/RealAmodal/OpenVega), [XDA thread](https://xdaforums.com/t/root-openvega-persistent-root-for-vega-os-fire-tv-sticks-4k-select.4810626/). The root chain, persistence design,
  and the 12-stick reliability rig are his work; this packet only describes them.
- **Spiral** ([NSSpiral](https://github.com/NSSpiral)) — credited by Amodal for the idea, support and contributions.
- We link and cite OpenVega; none of its code or binaries are vendored here.
