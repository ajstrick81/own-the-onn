# cleanframe-onn

A port of [CleanFrame](https://github.com/nthnclrk/CleanFrame) — a quiet,
remote-first home screen — from Samsung Tizen to the **onn 4K Plus Streaming**
(`coffey`, Google TV / Android 14).

> **Status: running as the home screen.** Installed on the owner's onn 4K Plus
> (`coffey`, build `URO4.260304.011.B1`). CleanFrame cannot win the HOME intent
> on coffey, so an accessibility service claims the HOME key and covers the
> stock home screen instead; nothing is disabled. Verified 2026-11-11 across a
> reboot. See [`docs/install.md`](docs/install.md) for what is and is not verified.

No root. No bootloader unlock. This is a sideloaded APK plus `adb` on the
owner's own device, and it does not touch the boot chain studied in the parent
repository.

## Why this is a small port

Upstream is a Tizen web app, and the entire Tizen surface lives in one file.
`app/device.js` is 143 lines exposing nine methods on `window.FrameDevice`;
`app/main.js` is 1,922 lines of UI with **no** Tizen calls at all. Upstream's key
map is already `{37:left, 38:up, 39:right, 40:down, 13:ok, 27:back}`, which is
exactly what Android WebView delivers for a D-pad.

So the port reimplements that one file and leaves everything else alone:

```
upstream app/main.js  (1922 lines)  ->  used verbatim, bar tools/patch-main.pl
upstream app/style.css (635 lines)  ->  used verbatim
upstream app/assets/   (16 MB)      ->  used verbatim, fetched not vendored
upstream app/device.js (143 lines)  ->  REPLACED  (assets/platform/device.js)
upstream app/config.xml (Tizen)     ->  REPLACED  (AndroidManifest.xml)
```

## How it fits together

| Piece | Role |
|---|---|
| `HomeActivity.kt` | Hosts the UI in a WebView, declares `CATEGORY_HOME`, routes the remote's BACK/HOME into the web layer |
| `DeviceBridge.kt` | `@JavascriptInterface` implementation of the nine capabilities: app discovery via `PackageManager`, launching via `Intent` |
| `IconPathHandler.kt` | Serves installed-app banners as `/icon/<package>.png` |
| `assets/platform/device.js` | ES5 shim re-exposing the bridge as `window.FrameDevice`, so `main.js` is untouched |
| `HomeGuardService.kt` | Accessibility service that routes HOME to CleanFrame and covers the stock home screen |
| `LivingPhotos.kt` | Opt-in Living photos: fetches the daily set and renders each photo's thumbnail, panel and blur materials on the TV |
| `AerialPlayer.kt` | Downloads each day's aerials to the TV, and plays one behind the transparent WebView once saved (Media3) |
| `LivingPathHandler.kt` | Serves Living photos at the wallpaper paths `main.js` already uses |
| `assets/platform/living.js` | Adds Living photos to upstream's wallpaper catalog, drives the Settings switch, the caption and the aerial hand-off |
| `tools/patch-main.pl` | The only edits to `main.js`: Home cap 9 -> 24, a HOME hook, OEM tiles, the Living photos switch and 30-second alternating rotation, Google TV labels |
| `tools/sync-upstream.sh` | Fetches upstream `app/` at the pinned tag, swaps in the Android `device.js` |

Assets are served over the virtual origin `https://appassets.androidplatform.net`
rather than `file://`, because CleanFrame persists preferences in `localStorage`
and Web Storage on a `file://` document is unreliable on modern WebView.

## Living photos (opt-in)

*Settings → Background → Living photos* fills Home with a fresh set each day,
weighted towards nature, landscape and architecture. About sixteen a day:

- **Apple aerials** (6, each from a different place): slow-motion landscapes and cityscapes (Yosemite,
  Patagonia, Iceland, Hong Kong at night…) playing **behind the tiles**, muted
  and looping, on a native video surface under the page.
- **Bing** (7, picked from its last 15 days) and **Windows Spotlight** (4):
  Microsoft's curated photographs of places, with place and photographer.
  Days whose photo is mainly an animal are skipped.
- **NASA Image and Video Library** (2): astronaut and Landsat photographs of
  Earth from orbit. Ground photos of people and hardware are skipped.

Each one is an ordinary CleanFrame wallpaper: it is in the picker under its
title, gets its own blur and frost glass, and a small caption bottom right on
Home gives its title, place and photographer or collection.

Switching the feature on starts on an aerial and sets *Rotation* to the new
**Every 30 seconds**: aerial, photo, aerial, photo, each kind working through
its own list, and each aerial picking up where it left off rather than
replaying its first half-minute. Any other interval works too, and the owner
can change it in *Rotation* as usual. With a Living wallpaper selected,
rotation moves through Living wallpapers only.

For an aerial, the glass and the picker use a still frame, taken without
downloading the clip: Apple's `.mov` files keep their index at the end, so the
first 8 MB and last 2 MB go into a sparse file that `MediaMetadataRetriever`
can read.

**Aerials are saved to the TV before they play.** Each day's six clips
(2K HEVC, about 140-270 MB each, roughly 1-1.5 GB a day) download one at a time in the
background into the app's private storage. An aerial plays only once its whole
file is on the TV, and then reads only from local storage, so playback never
waits on the network; until then its turn shows its still frame, and it starts
playing by itself when the download finishes. Settings shows the progress
("Saving aerials to the TV: 2 of 6, 45%"). A stopped download resumes where it
left off the next time Home opens. Downloads stop rather than leave less than
1 GB free on the TV. When a day's set is complete, the previous day's clips
are deleted, so storage holds about one day's worth.

**Keeping a set.** A set the owner likes can be kept as it is: no daily
refresh, and nothing new downloaded, until the hold is cleared or Living
photos is switched off. Settings then reads "kept as is". There is no
on-screen control yet; in debug builds it is set over adb, which can also add
specific aerials from `res/raw/aerials.json` to the kept set:

```bash
adb shell am start -n com.cleanframe.onn/.HomeActivity --ez living_hold true
```

```bash
adb shell am start -n com.cleanframe.onn/.HomeActivity --esa living_add_aerials https://sylvan.apple.com/Aerials/2x/Videos/<clip>.mov
```

`--ez living_hold false` goes back to a new set each day. Release builds
ignore both.

**Privacy and data.** It is **off by default**, and while off the app's own
code makes no network request. This is the only reason the APK declares
`INTERNET` (Media3 also merges in `ACCESS_NETWORK_STATE`). One caveat measured
on coffey: once the app holds `INTERNET`, each cold start of the WebView makes
three DNS lookups (about 300 bytes, no connection follows) even with the
feature off; WebView Safe Browsing and metrics are disabled in the manifest
and did not change this, so the names are still to be identified. When on, it contacts only the hosts in `LivingPhotos.ALLOWED_HOSTS`
over HTTPS (NASA, `www.bing.com`,
`fd.api.iris.microsoft.com`, `res.public.onecdn.static.microsoft`,
`sylvan.apple.com`), with no account, key or identifier beyond a generic user
agent. Photos refresh once a day, using about 60 MB, and the day's aerials
about 1-1.5 GB more. Videos play only while Home is on screen. Switching it off
stops any download and deletes the photos and saved aerials. The page itself still
loads nothing from the internet.

`sylvan.apple.com` is signed by Apple's own root certificates, which Android
does not carry. `res/xml/network_security_config.xml` trusts Apple's three
public roots (`res/raw/apple_root_ca*.cer`, SHA-256 in that file) for that one
host only. Everything else uses Android's trust store, and cleartext is off.

**Rights.** NASA's imagery is generally not copyrighted. Bing, Spotlight and the aerials belong to Microsoft, their
photographers and Apple: they are shown on the owner's TV as those services
serve them, credited on screen, and never copied into this repository. The
aerial URL list (`res/raw/aerials.json`) is the landscape and cityscape subset
of [Aerial for Windows](https://github.com/AerialWindows/Aerial)' list (MIT).

The idea, and these sources, come from
[Aura](https://github.com/cookedzera/aura-tv) (MIT). No Aura code or images are
included.

## Build

```bash
tools/sync-upstream.sh && ./gradlew :app:assembleDebug
```

Full device steps, including how to promote it to the home screen and how to
undo that, are in [`docs/install.md`](docs/install.md).

## Upstream assets are fetched, never committed

`app/src/main/assets/web/` is git-ignored. Upstream's `app/` directory is ~16 MB
of wallpapers, materials, licensed icon sets and fonts whose
`THIRD_PARTY_NOTICES.md` does not certify redistribution rights, and this
repository's own rule is to keep vendor blobs out of git. `UPSTREAM` pins the
revision (`v0.7.0`, commit `845f332`) and `sync-upstream.sh` verifies the tag
still resolves to that commit before copying anything.

Upstream's paid Pangram fonts are not involved: `app/assets/private-fonts.css`
is an empty stub in the public tree, so nothing proprietary is fetched.

## Licence

Port code here is MIT, matching upstream. Upstream's fonts, photographs and
icons keep their own terms — see upstream `THIRD_PARTY_NOTICES.md`.

Credit for the design, and for the clean platform seam that made this port a
single file, goes to [nthnclrk/CleanFrame](https://github.com/nthnclrk/CleanFrame).
