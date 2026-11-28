# Sources — jarvis2 XDA artifacts (2026-11-28)

| Item | Where | Pin | Notes |
|---|---|---|---|
| Thread | <https://xdaforums.com/t/2024-onn-4k-pro-development-thread.4670272/page-12> | page 12, relayed 2026-11-28 | Not fetchable from the cloud session (XDA client error), so posts and authors aren't quoted here. Files arrived as maintainer uploads |
| Screenshot | attachment "Onn Pro V2 Android TV OS build.png" | Tukufu52, 2026-11-21 03:07; SHA-256 `b45c73d7…0f0a` | Not committed (shows the unit's Netflix ESN) |
| Patched init_boot, root guide, NetBlock, Net Switch, KsuWebUI | thread attachments | SHA-256s in [`SHA256SUMS.txt`](SHA256SUMS.txt) | Bytes kept off-repo |
| NetBlock | <https://github.com/MeowDump/NetBlock> | `module.prop` `version=v1`, `versionCode=1000` | No license file in the zip |
| Net Switch | <https://github.com/Rem01Gaming/net-switch> | `1.2 (54-64b5764-release)` | Apache-2.0 |
| KsuWebUIStandalone | <https://github.com/5ec1cff/KsuWebUIStandalone> | APK package `io.github.a13e300.ksuwebui`, 1.0-34 | Named by Net Switch's `action.sh` |

## Verbatim field dump (from `scripts/initboot_inspect.py`)

```
header v4, kernel 0 bytes, ramdisk 1806543 bytes
AVB footer: original image size 1814528, vbmeta 832 bytes, algorithm 0 (0 = unsigned, hash-chained)
  hash descriptor: partition init_boot, image_size 1851392, salt 9c36d1cb9303ad93fda0f340d31b24ccf8892ee3a1d9198bb6b94acf0772d625, digest 9c909605ef9523554a7956dfe32bb1c0232c2be15898782614acd83204899ac2
  property com.android.build.init_boot.os_version = 14
  property com.android.build.init_boot.fingerprint = onn/jarvis2/jarvis2:14/URO3.260203.035.A1/15640252:user/release-keys
  property com.android.build.init_boot.security_patch = 2026-06-01
--- .backup/.magisk
KEEPVERITY=false
KEEPFORCEENCRYPT=false
RECOVERYMODE=false
VENDORBOOT=false
PREINITDEVICE=metadata
SHA1=cd52886a85583fa062d76aa94d754238b0f9c94f
ro.bootimage.build.date=Mon Jun 15 01:03:17 UTC 2026
```

Screenshot (transcribed): Android TV OS 14 · SPL June 1, 2026 · Kernel `5.15.196-android14-11-g3d26c188ef7e-ab14657224
#1 Sat Jan 3 21:52:40 UTC 2026` · Build `URO3.260203.035.A1.15640252`.
