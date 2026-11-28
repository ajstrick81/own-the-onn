#!/usr/bin/env python3
"""Read-only inspector for an Android boot-image-v4 `init_boot` (stock or Magisk-patched).

Prints: header fields, the AVB footer's hash descriptor + property descriptors, the ramdisk
file list with SHA-256 prefixes, `system/etc/ramdisk/build.prop`, and Magisk's `.backup/.magisk`
config when present. Writes nothing. Needs `pip install lz4` for lz4-legacy ramdisks.

Usage: python3 -I initboot_inspect.py <init_boot.img>
"""
import hashlib
import lzma
import struct
import sys


def avb(d):
    f = d[-64:]
    if f[:4] != b"AVBf":
        print("AVB footer: none")
        return
    _, _, orig, vbo, vbs = struct.unpack_from(">IIQQQ", f, 4)
    vb = d[vbo:vbo + vbs]
    authsz, auxsz = struct.unpack_from(">QQ", vb, 12)
    alg = struct.unpack_from(">I", vb, 28)[0]
    doff, dsz = struct.unpack_from(">QQ", vb, 96)
    print(f"AVB footer: original image size {orig}, vbmeta {vbs} bytes, algorithm {alg} (0 = unsigned, hash-chained)")
    aux = vb[256 + authsz:256 + authsz + auxsz]
    p = doff
    while p < doff + dsz:
        tag, nb = struct.unpack_from(">QQ", aux, p)
        body = aux[p + 16:p + 16 + nb]
        if tag == 0:
            kl, vl = struct.unpack_from(">QQ", body, 0)
            print(f"  property {body[16:16 + kl].decode()} = {body[17 + kl:17 + kl + vl].decode()}")
        elif tag == 2:
            isz = struct.unpack_from(">Q", body, 0)[0]
            pl, sl, dl = struct.unpack_from(">III", body, 40)
            q = 40 + 16 + 60
            print(f"  hash descriptor: partition {body[q:q + pl].decode()}, image_size {isz}, "
                  f"salt {body[q + pl:q + pl + sl].hex()}, digest {body[q + pl + sl:q + pl + sl + dl].hex()}")
        p += 16 + nb


def ramdisk(rd):
    if rd[:4] == b"\x02\x21\x4c\x18":
        import lz4.block
        out, p = b"", 4
        while p + 4 <= len(rd):
            n = struct.unpack_from("<I", rd, p)[0]
            if n == 0x184C2102:
                break
            p += 4
            out += lz4.block.decompress(rd[p:p + n], uncompressed_size=8 << 20)
            p += n
        return out
    return rd


def cpio(d):
    p, files = 0, {}
    while True:
        h = d[p:p + 110]
        if h[:6] not in (b"070701", b"070702"):
            raise SystemExit(f"bad cpio magic at {p}")
        fld = lambda i: int(h[6 + 8 * i:14 + 8 * i], 16)
        mode, size, nsz = fld(1), fld(6), fld(11)
        name = d[p + 110:p + 110 + nsz - 1].decode()
        p = (p + 110 + nsz + 3) & ~3
        data = d[p:p + size]
        p = (p + size + 3) & ~3
        if name == "TRAILER!!!":
            return files
        files[name] = (mode, data)


def main(path):
    d = open(path, "rb").read()
    print(f"file {path}: {len(d)} bytes, sha256 {hashlib.sha256(d).hexdigest()}")
    if d[:8] != b"ANDROID!":
        raise SystemExit("not an Android boot image")
    ks, rs = struct.unpack_from("<II", d, 8)
    hv = struct.unpack_from("<I", d, 40)[0]
    print(f"header v{hv}, kernel {ks} bytes, ramdisk {rs} bytes")
    avb(d)
    files = cpio(ramdisk(d[4096:4096 + rs]))
    print("ramdisk:")
    for name, (mode, data) in files.items():
        tag = hashlib.sha256(data).hexdigest()[:16] if data else ""
        print(f"  {mode:06o} {len(data):8d} {name} {tag}")
    for name in ("system/etc/ramdisk/build.prop", ".backup/.magisk"):
        if name in files:
            print(f"--- {name}\n{files[name][1].decode(errors='replace')}")
    if ".backup/init.xz" in files:
        stock = lzma.decompress(files[".backup/init.xz"][1])
        print(f"stock first-stage init (from .backup/init.xz): {len(stock)} bytes, sha256 {hashlib.sha256(stock).hexdigest()}")


if __name__ == "__main__":
    main(sys.argv[1])
