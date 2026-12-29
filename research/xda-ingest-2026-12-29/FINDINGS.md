# Findings — XDA and GitHub ingest, 2026-12-29

> Everything about YOC, SNA, jarvis2 and wayne here is **donor evidence**. It can strengthen a coffey hypothesis, but it
> never makes a coffey cell **P**. Sources and commit pins are in [`SOURCES.md`](SOURCES.md).

## F1 — The adb-shell TEE unlock is reported on two sibling models, one with coffey's chip (R)

The call is the one coffey exposes (C21): open `/dev/tee0` from an adb shell, open a session to AVB trusted app
`023f8f1a-292a-432b-8fc4-de8471358067`, send command 3 with value 0, then reboot and wipe.

| Unit | Chip | Build / bootloader | Slot | Reported result | Source |
|---|---|---|---|---|---|
| jarvis2 (US) | **S905X5M** | `15640252` / `01.01.260525.135322` | `_b` | One write from a normal adb shell, state 1 → 0; still 0 and orange after completed normal boots; persistent Magisk root | OpenEnsemble `docs/RESULTS.md`, 2026-11-10 |
| jarvis2 (US) | **S905X5M** | `15640252` | `_a` | "Successful community unlock and root installations" | same file, 2026-11-13 |
| jarvis2 (Canada/ROW) | **S905X5M** | `15016191` / `01.01.260304.134947` | `_a` | Contributor reports unlock and root; OpenEnsemble hasn't tested it | OpenEnsemble `docs/ROW.md`, PR #4 |
| YOC | S905Y4 | `16202347` | n/s | `ro.boot.flash.locked=0` | XDA post-90832805 (C25) |
| YOC | S905Y4 | `16202347` | n/s | Orange, `flash.locked=0`; `fastbootd` says unlocked, bootloader fastboot still refuses | JacksonNorrisPreston, 2026-12-18 |
| YOC | S905Y4 | `16202347` | `_b` | Unlock plus Magisk 30.7 through `fastbootd` (`boot_b`); not an uninterrupted wizard run | OneClick issue #4, 2026-12-28 |

n/s = not stated in the source.

**Correction to our 2026-11-12 ingest.** `ONN-PRO-UNLOCK-MECHANISM.md` §2 said the 2026 transport "is not named on any
2026 page". That was true of the pages, but the source names it. OpenEnsemble's `native/unlock_once.c`
(first commit `b7cdef7`, 2026-11-11; read at `b33fb5c9`) requires uid 2000, opens `/dev/tee0`, and does
read → write (command 3, value 0) → read. The YOC tool reviewed on 2026-12-04 (C26) is a port of this file: a `diff`
shows only identity checks changed (serial prefix, fingerprint, device name).

**Why it matters for coffey.** C25's weak point was the chip: YOC is an S905Y4, with a different TEE and bootloader
build. jarvis2 is an S905X5M like coffey. The ROW bootloader is also stamped `260304`, one day before coffey's
`260305`. A build stamp shows timing, not identical code, so coffey's own acceptance of the write stays **H** and what
its BL33 does with it stays **U** (C13).

**Reports left out of the table because they don't show the call working:**
- OneClick marks the 2024 Pro (SNA, `16202347`) "tested on hardware", but tells still-locked owners to build an unlock
  helper first. It doesn't say whether the unlock step was part of the test.
- XDA post-90880522 (2026-12-28): a YOC on `URO1.250103.029.C1`, "Got it unlocked using OneClick." OneClick requires an
  exact build match and has no profile for that one, so how it worked is unclear.

**Still not reported by anyone:** a relock. JacksonNorrisPreston ships a `relock_once.c`, but the README says it is
untested. C25 risk #2 stands.

## F2 — Two more coffey units read "locked"; the shell path was already open on `15051976` (R)

| Unit | Build | Slot | Read | Source |
|---|---|---|---|---|
| Owner unit | `16202347`, bootloader `01.01.260305.112513` | `_a` | 1 (**P**, C21/C26) | this repo |
| Second coffey | `16202347`, same bootloader | n/s | 1, nothing written | onn-unlock-probe issue #1, 2026-11-30 |
| Third coffey | **`15051976`**, SPL 2026-03-01 | `_b` | 1, write count 0; `/dev/tee0` is `crw-rw-rw- system drmrpc u:object_r:drm_device:s0` | OneClick issue #2, 2026-12-20 |

The third unit corrects a reading in the YOC report, graded H there, that later `URO4.260304.*` builds opened
`/dev/tee0` to the shell. On coffey it was already open on the original build. That fits C22, which found the SELinux
policy byte-identical between the two builds.

No coffey write, unlock or brick report was found in the pages listed in `SOURCES.md`. `BeeZaa7/Onn-4k-Plus-Root` is
coffey-specific but only tries the standard fastboot unlock commands. OneClick has no coffey unlock, and its coffey
temporary root accepts only `URO4.260304.011.B1`, so it refuses the owner unit's current build.

## F3 — App-reachable overflow in root `systemcontrol`, used to unlock a jarvis2 (R); coffey H

`tlsnine/ONN-4K-Pro-Simple` (XDA thread 4813680, 2026-12-19) reaches the same trusted app without adb.

**Mechanism, as the author documents it.** `sysSSMReadNTypes` and `sysSSMWriteNTypes` on
`vendor.amlogic.hardware.systemcontrol@1.1::ISystemControl` take a caller-supplied byte count. Inside `libpqcontrol`,
`Cpq_SSMReadNTypes` and `Cpq_SSMWriteNTypes` pass that count along with the address of a **4-byte** stack variable. The
layer below rejects only a null buffer and a zero count. An oversized write call copies stack contents into a file the
app can read back, and an oversized read call overwrites the stack. The result is code running as uid 0 in the
`system_control` domain, which may open `/dev/tee0`.

**Independent support: the same flaw is in public Amlogic donor source.** In `Amlogic-Lineage`
frameworks @ `9f87fb04` (hash-matched to our 2026-11-02 manifest):
- `CPQControl.cpp:5012` declares `int value = 0;` and calls `SSMReadNTypes(id, data_len, &value, offset)`.
- `SSMAction.cpp:245` and `:271` check only `data_buf == NULL` and `data_len == 0`.
- `SystemControlService.cpp:719–732` and `SystemControlHal.cpp:1010–1015` pass the length through unchanged.

So this is old shared Amlogic code, not something specific to jarvis2.

**How good is the evidence?** Good for the overflow and for `/dev/tee0` access, thinner for the unlock itself:
- The stage 4 log shows `system_control` opening `/dev/tee0` read/write with return code 0. The two committed
  screenshots show the stage 3 marker, not an unlocked box.
- The stage 5 and 6 logs show `state=0`, but with `len=0 raw=`, which alone can't separate a real 0 from no data. The
  runbook itself says stage 6's `state=` isn't proof.
- The README reports `flash.locked=0`, orange and Magisk root. No capture of those properties is in the repo, and the
  runbook's status section still says stage 5 was never run live.
- One unit, ROW `15016191`, slot `_a`. The author says US `15640252` is untested.

**What coffey already has:**

| Link in the chain | coffey | Grade |
|---|---|---|
| Third-party apps can find and call `systemcontrol` | yes (C15) | P (policy) / U (end to end) |
| Interface library `…systemcontrol@1.1.so` | SHA-256 `df156fc0…9095`, **identical** to the hash the author gives for jarvis2 | P (coffey hash) / R (jarvis2 hash) |
| `system_control` may write `param_tv_file` and `drm_device`; `/dev/tee0` is labelled `drm_device` | yes (authorization study; C26) | P |
| `Cpq_SSM{Read,Write}NTypes` has no size check | **not checked** | **H** |

**What it would change for coffey:**
- **Not needed for the unlock.** An adb shell already reaches the trusted app (C21).
- **A fallback** if an update closes the shell's access to `/dev/tee0`.
- **A deterministic uid 0 foothold** without the GhostLock kernel race, though confined to the `system_control` domain.
  That domain can't write `bootloader`, `boot`, `vbmeta`, `super`, `misc` or `param` (C15). The author also logged
  denials for `misc` and for an `env` query on jarvis2.
- **A security problem on a stock box.** If coffey has the flaw, any installed app could use it, up to unlocking and
  wiping the box. That's a reason to be careful with sideloaded apps until the check is done.
- jarvis2's `systemcontrol` also imports `system()` (the author's chain calls it), which bears on vector #10.

The published addresses are specific to jarvis2's binaries. Nothing here ports them.

### The offline check (vector #12)

On the maintainer's machine, against the captured coffey `vendor` tree. Read-only, no device step.

```sh
# 1. Record identity
sha256sum vendor-ex/lib/libpqcontrol.so vendor-ex/bin/systemcontrol

# 2. Find the exact symbol names
python -I research/coffey-systemcontrol-authz-2026-11-03/scripts/elfsyms.py vendor-ex/lib/libpqcontrol.so "SSM(Read|Write)NTypes"

# 3. Disassemble each one (repeat per symbol from step 2)
llvm-objdump -d --triple=thumbv8a-linux-android --disassemble-symbols=<symbol> vendor-ex/lib/libpqcontrol.so
```

- **Flaw present → P:** `Cpq_SSMReadNTypes` hands the caller's length and a stack address to `SSMAction::SSMReadNTypes`,
  and neither function compares the length with an upper limit.
- **Bounded dead end:** either function rejects or clamps lengths above 4.
- If the symbols aren't in `libpqcontrol.so`, run step 2 on `systemcontrol` and `libsystemcontrolservice.so`.
- This covers `15051976`. The owner unit runs `16202347`, so a P result needs that build's libraries hashed too.

## F4 — Lessons for the Pro's first boot and unlock (R)

**Updates during setup** (`wayne` guide thread; a different chip, so this is about the setup flow only):
- Two users had the update try to install despite the blocks. One saw it at the step where the two sign-in domains are
  unblocked, and pulled the power each time.
- The guide says that once an update has started downloading, pull the power **and factory-reset from recovery** before
  retrying. Our plan only said to pull the power.
- The guide expects the update message to flash a few times and then fail. That alone isn't a reason to stop.
- The author's theory (**H**) is that UniFi's "blocked" web page is what makes the update fail. A resolver that returns
  a null address may behave differently.
- The method also worked on a YOC that was looping on forced updates (XDA post-90870497, and post #28 of the guide).

**jarvis2 failures reported in OpenEnsemble's issues:**
- **Issue #1 (2026-11-11), a bricked jarvis2:** `15640252`, slot `_b`, still locked, stops at the onn logo. The
  suspected cause, not confirmed, is a patched `init_boot_b` written without unlocking first. Closed with no recovery
  reported.
- **Issue #11 (2026-12-16):** a US jarvis2 on build `14605042` was stopped in setup by "Unsupported region" / "VPN
  detected". Open, no replies.

**The unlock reboot isn't fully automatic on jarvis2.** The box lands in Android Recovery and the owner has to choose the
factory reset there (OpenEnsemble `docs/RECOVERY.md` and tlsnine's README agree). The YOC post called it automatic.
