#!/usr/bin/env python3
"""Read-only triage: does an ELF import a command-execution sink, and does it carry
strings that look like shell-command templates built from caller input?

For each ELF given:
  1. undefined dynamic symbols that run commands or set properties
     (system, popen, exec*, posix_spawn*, fork/vfork, __system_property_set, ...);
  2. printable strings that contain a printf conversion (%s/%d) AND a shell-ish token
     (mount, rm, cp, chmod, sh -c, /system/bin/, /vendor/bin/, ;, &&, |, >).

A hit is a lead, not a bug: the next step is tracing the call sites back to an
interface method in a disassembler. No hit in (1) is a bounded negative for the
"string pasted into a shell" class in that file.

Dependency-free. Usage: python3 -I shellsink_scan.py <elf> [<elf> ...]
"""
import re
import struct
import sys

SINKS = re.compile(
    r"^(system|popen|execl|execlp|execle|execv|execvp|execvpe|execve|fexecve|"
    r"posix_spawnp?|fork|vfork|__system_property_set|property_set|"
    r"_ZN7android4base11SetProperty.*|android_fork_execvp.*|logwrap_fork_execvp)$"
)
FMT = re.compile(rb"%[-0-9.]*[sdux]")
SHELLISH = re.compile(
    rb"(\bmount\b|\bumount\b|losetup|\brm\b|\bcp\b|\bmv\b|chmod|chown|\bdd\b|\bsh\b|"
    rb"/system/bin/|/vendor/bin/|/bin/sh|busybox|;|&&|\|\||\s\|\s|\s>\s?/|echo )"
)


def sections(d):
    is64 = d[4] == 2
    if is64:
        shoff, = struct.unpack_from("<Q", d, 0x28)
        shentsize, shnum, shstrndx = struct.unpack_from("<HHH", d, 0x3A)
        fmt = "<IIQQQQIIQQ"
    else:
        shoff, = struct.unpack_from("<I", d, 0x20)
        shentsize, shnum, shstrndx = struct.unpack_from("<HHH", d, 0x2E)
        fmt = "<IIIIIIIIII"
    out = []
    for i in range(shnum):
        name, typ, _, _, off, size, link, _, _, entsize = struct.unpack_from(fmt, d, shoff + i * shentsize)
        out.append({"name": name, "type": typ, "off": off, "size": size, "link": link, "entsize": entsize})
    strtab = out[shstrndx] if shstrndx < len(out) else None
    for s in out:
        if strtab:
            e = d.index(b"\0", strtab["off"] + s["name"])
            s["sname"] = d[strtab["off"] + s["name"]:e].decode(errors="replace")
        else:
            s["sname"] = ""
    return out, is64


def undefined_dynsyms(d, secs, is64):
    names = set()
    for s in secs:
        if s["type"] != 11:  # SHT_DYNSYM
            continue
        strs = secs[s["link"]]
        ent = s["entsize"] or (24 if is64 else 16)
        for i in range(1, s["size"] // ent):
            o = s["off"] + i * ent
            if is64:
                st_name, _, _, st_shndx = struct.unpack_from("<IBBH", d, o)
            else:
                st_name, = struct.unpack_from("<I", d, o)
                st_shndx, = struct.unpack_from("<H", d, o + 14)
            if st_shndx == 0 and st_name:
                e = d.index(b"\0", strs["off"] + st_name)
                names.add(d[strs["off"] + st_name:e].decode(errors="replace"))
    return names


def templates(d, secs):
    hits = []
    for s in secs:
        if s["sname"] not in (".rodata", ".rodata.str1.1", ".rodata.str1.4", ".data.rel.ro", ".rodata.str"):
            continue
        blob = d[s["off"]:s["off"] + s["size"]]
        for m in re.finditer(rb"[\x20-\x7e]{6,}", blob):
            t = m.group()
            if FMT.search(t) and SHELLISH.search(t):
                hits.append(t.decode())
    return hits


def main(paths):
    for p in paths:
        d = open(p, "rb").read()
        if d[:4] != b"\x7fELF":
            print(f"== {p}: not an ELF")
            continue
        secs, is64 = sections(d)
        sinks = sorted(n for n in undefined_dynsyms(d, secs, is64) if SINKS.match(n))
        tmpl = templates(d, secs)
        print(f"== {p} ({'64' if is64 else '32'}-bit)")
        print(f"  command/property sinks imported: {', '.join(sinks) if sinks else 'none'}")
        print(f"  shell-like format strings: {len(tmpl)}")
        for t in tmpl[:60]:
            print(f"    {t}")


if __name__ == "__main__":
    main(sys.argv[1:])
