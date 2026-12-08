# Spotify 432 Hz — Morphe patch

Retunes Spotify's playback to A4 = 432 Hz (−31.8 cents, tempo unchanged) and adds a small
`432` / `440` toggle to the now-playing screen that retunes the stream that is already
playing and remembers the choice across restarts.

Everything ships **inside the patch bundle**: patching and signing in Morphe Manager is all
you need. There is no separate repackaged APK to download — the project publishes patches
only, never prebuilt APKs.

- Patch bundle: `patches/build/libs/patches-<version>.mpp` (also published as a release asset)
- Build/update notes for maintainers: [UPDATING.md](UPDATING.md)

## Supported setup

| | |
| --- | --- |
| **Architecture** | **arm64-v8a** (64-bit ARM) only — the hook library is built for that ABI and nothing else |
| **Android version** | **17 (API 37) or later** — the pitch API (`AAudioStream_setPlaybackParameters`) was introduced in API 37 |
| **Spotify version** | **9.2.8.2978** — newest verified; also 9.2.6.2785, 9.2.4.2659 and 9.2.4.2644 (see [Supported Spotify versions](#supported-spotify-versions)) |
| **Root** | not needed; the hook runs inside Spotify's own process |
| **Package** | `com.spotify.music`, universal APK |

> [!WARNING]
> **This was tested on exactly one device: a Google Pixel 10 Pro XL running Android 17, with
> Spotify 9.2.8.2978 and 9.2.6.2785.** Every other phone, every OEM skin (One UI, HyperOS, ColorOS,
> OriginOS, Nothing OS, Hello UI, …) and every other Android build is **untested**. It may
> work, or the device's audio stack may refuse the pitch (see the test steps below — they tell
> you within a minute).

Devices that meet the requirements on paper are the arm64 ones on Android 17: Pixel 6 through
10a (plus Pixel Fold/Tablet), Samsung One UI 9 (S23/S24/S25/S26, Z Fold/Flip 5–8, recent A
series), OnePlus/OPPO/Realme on ColorOS 17, Xiaomi on HyperOS 4, vivo/iQOO on OriginOS 7,
Nothing OS 5, Motorola Hello UI, Honor. That list is a guess from the OS requirement, not a
test result.

## Supported Spotify versions

Morphe only offers the patch for the versions in `Constants.kt`, which is this list:

| Spotify | Status | Notes |
| --- | --- | --- |
| **9.2.8.2978** | **verified** | newest build tested on device: `pitch applied … rc=0`, the chip retunes the live stream both ways |
| **9.2.6.2785** | **verified** | same device test, same result |
| **9.2.4.2644** | **verified** | the version [Spicetify's bundle](#using-it-together-with-other-spotify-patches) targets; played on the test device after a one-time full uninstall: `pitch applied … rc=0`, the chip is added to the player row, and the toggle retuned the live stream in both directions |
| **9.2.4.2659** | **verified** | the other 9.2.4 build the community bundles offer; installed over 9.2.4.2644 and played: `pitch applied … rc=0`, the chip is in the player row and the toggle retuned the live stream in both directions |

The list is deliberately just these four: the three versions the community bundles offer
(9.2.6.2785, 9.2.4.2659, 9.2.4.2644) plus the newest Spotify build, so every supported version
is one you can combine with other patches and play today. Any other version is refused by
Morphe — the patch is not offered for it.

## Will it work on my phone?

| Android | 432 Hz | Why |
| --- | --- | --- |
| **17+ (API 37), arm64** | **supported** | the AAudio pitch API exists and Spotify's renderer uses it |
| 16 and older (API ≤ 36) | no | AAudio has no pitch parameter before API 37, and Spotify does not fall back to a Java `AudioTrack` the patch could reach |
| 32-bit (`armeabi-v7a`) or x86 | no, as shipped | there is no `libaaudio432.so` for those ABIs; building one means adding the target in `native/build.sh` |

An x86_64 Android 17 emulator would work the same way once an x86_64 build of the hook
exists; the patch itself is ABI-agnostic.

## How the audio hook works — dynamic patching, no fixed paths

Nothing is patched on disk and no address, offset or absolute library path is hardcoded.

- **Finding the engine.** When `libaaudio432.so` is loaded, it walks the modules already
  mapped into Spotify's process (`dl_iterate_phdr`) and matches the playback engine by name
  among them (`liborbit-jni-spotify.so`). No filesystem path is opened and none is assumed.
- **Finding the hook point.** It parses that module's own dynamic tables (`PT_DYNAMIC`,
  `DT_SYMTAB`, `DT_JMPREL`, `DT_RELA`) and looks for the relocation whose symbol is `dlsym`.
  The slot address comes from the module's relocations at runtime — there is no fixed offset
  to go stale.
- **Taking over the stream.** Its replacement answers `AAudioStreamBuilder_openStream` (and
  the buffer-capacity setter) with wrappers, resolves the real functions through
  `dlopen("libaaudio.so")` + `dlsym`, and after each stream opens calls
  `AAudioStream_setPlaybackParameters(pitch = 432/440, speed = 1.0)` on it. Every reopened
  stream (track change, pause/resume, Bluetooth/USB route change) is retuned the same way.
- **Java side.** The only two injections are fingerprint *matches*, not fixed offsets:
  `AudioDriver.<clinit>` (loads the library) and `NowPlayingActivity.onResume` (installs the
  chip). The chip is attached to the row found by resource **name**
  `com.spotify.music:id/revised_template_overlay_footer`. If Spotify renames any of these the
  patch refuses to apply instead of writing to the wrong place.
- **Nothing at rest is modified.** The APK on disk is the patched APK; at runtime the module
  is only changed in memory, inside Spotify's process.

## Install

1. Install [Morphe Manager](https://morphe.software/).
2. Add this repository as a patch source (or import `patches-<version>.mpp` from a release).
3. Select **Play at 432 Hz**, pick your own Spotify APK (**9.2.8.2978**, or any of the other
   versions above), patch, install.
4. Uninstalling the Play Store build first is required once: the patched APK is signed with a
   different key. Turn off Play Store auto-updates for Spotify afterwards.

## Using it together with other Spotify patches

`Play at 432 Hz` is an ordinary Morphe patch, so it can run in the same patching pass as any
other bundle that supports the same Spotify version: add both sources in Morphe Manager,
select this patch plus the other bundle's patches, and patch once. The 432 Hz changes are
limited to `AudioDriver.<clinit>`, `NowPlayingActivity.onResume` and its own
`lib/arm64-v8a/libaaudio432.so`, so it does not touch the screens, layouts or classes the other
patches edit. When two patches really do want the same method Morphe reports the clash,
instead of one silently overwriting the other.

The community bundle this is checked against is
[Spicetify's Morphe patches](https://github.com/spicetify/morphe-patches) (`patches-1.3.0.mpp`),
which targets **9.2.4.2644**:

| Spicetify patch | Default |
| --- | --- |
| Clean sharing links | on |
| Hide Home and Browse ads | on |
| Hide Premium tab | on |
| Hide player ad cards | on |
| Pin shortcuts on Home | on |
| Spicetify extensions | on |
| Theme colors | on |
| Local files from a server | off |

All eight apply on **9.2.4.2644** in the same run as `Play at 432 Hz`, so one 9.2.4.2644 APK can
carry both. 9.2.4.2644 itself is verified on the test device (pitch `rc=0`, chip in the player
row, toggle retunes the live stream); a combined 9.2.4.2644 + Spicetify APK was built but not
flashed, so the test steps below are what to run on it.

A bundle that only targets a version which is not in the list above (for example Spicetify's
older 9.1.80.2221 or 9.1.88 builds) cannot be combined with this patch: Morphe greys out every
patch whose targets do not include your APK's version, so pick a version both bundles support.

## Test it on your device

You need `adb` (or a logcat reader app on the phone, filtering the tag `AAudio432`).

```bash
# 0. What is this phone?
adb shell getprop ro.product.cpu.abilist     # needs arm64-v8a
adb shell getprop ro.build.version.sdk       # needs 37 or higher
adb shell getprop ro.product.model

# 1. Clear the log, then play any track in Spotify
adb logcat -c
# (tap a song and let it play for a few seconds)

# 2. Read the hook's own log lines
adb logcat -d -s AAudio432
```

### Expected result on a working device

```
AAudio432: loading: hooking Oboe AAudio lookup for 432 Hz
AAudio432: liborbit-jni-spotify.so: patched 1 dlsym GOT slot(s)
AAudio432: hook ready: patched_targets=1
AAudio432: Oboe resolved AAudioStreamBuilder_openStream -> hooked
AAudio432: AAudioStreamBuilder_openStream -> 0
AAudio432: pitch applied: ratio 0.9818182 (432/440), speed 1.0, rc=0
AAudio432: stream: burst=4096 capacity=8192 buffer=8192 perfMode=11
```

`rc=0` is the line that matters: the stream accepted the pitch. To confirm by ear, play a
song you know well — the difference is about a third of a semitone flat, and it is easiest to
hear against a 440 Hz reference tone or a tuner app.

### Then test the toggle

Open the player, press the `432` / `440` label once. Expected lines:

```
Spotify432Hz: toggle: A4 = 440 Hz
Spotify432Hz: toggle: state persisted
AAudio432: pitch toggled to 1.0000000 (A4 440)
AAudio432: live stream pitch -> 1.0000000, rc=0
```

Restart Spotify afterwards: the chip should come back on the same value, and the first
stream of the new session should log `pitch applied: ratio 0.9818182 …` when 432 is selected.

### If it does not work

| What you see | Meaning |
| --- | --- |
| No `AAudio432` lines at all | The `.so` was not loaded — check the patched APK contains `lib/arm64-v8a/libaaudio432.so`, and that the CPU is arm64. |
| `loading: hooking Oboe AAudio lookup` but no `patched 1 dlsym GOT slot(s)` | Spotify's engine changed (no longer resolves AAudio through `dlsym`), or it was already resolved before the hook loaded — paste the full log. |
| `AAudioStream_setPlaybackParameters not exported by libaaudio` | Android 16 or older — there is no pitch API to call. |
| `setPlaybackParameters failed: rc=-…` | The device's audio stack refused pitch on that stream (offloaded/MMAP streams are the usual cause). Paste the full log — the `stream:` line above it says which path was used. |
| Pitch applied, sound has dropouts | The buffer bump did not stick; report the `stream:` line (`burst`/`capacity`/`buffer`) with the device model. |
| Toggle logs but the pitch does not change | The stream may have been reopened; check for a new `pitch applied` line, and that only one Spotify instance is running. |

Please report results in an issue with: phone model, Android version and SDK, Spotify
version, the `adb shell getprop ro.product.cpu.abilist` output, and the full `AAudio432` log.

`INSTALL_FAILED_VERSION_DOWNGRADE` while switching between patched builds: Android refuses to
install an older Spotify over a newer one. `adb install -d`, `pm install -r -d` and an
installer session with a downgrade request all still fail once the newer build has run — and
even `pm uninstall -k` does not help, because the kept data belongs to the newer version
(`Downgrade detected on app uninstalled with DELETE_KEEP_DATA`). The only way down is a full
uninstall, which also clears Spotify's data, so you have to log in again:

```bash
adb uninstall com.spotify.music
adb install <the APK you patched>.apk
```

Upgrading to a newer patched build (`9.2.4.2644` → `9.2.8.2978`) needs none of this and keeps
the account logged in.

## Ignore car repeat

A second, independent patch in the same bundle: **Ignore car repeat**. Some car head units —
Ford SYNC is the one it was written for — send an AVRCP "repeat single track" command when
playback starts and keep re-sending it, so a song started from search loops forever and the
loop button in the player cannot turn it off. The patch ignores repeat changes that arrive
from external controllers (the car, Bluetooth remotes, the lock screen) by turning Spotify's
`MediaSessionCompat.Callback.onSetRepeatMode` into a no-op; the loop button inside Spotify
still works. It ships no native code, has no Android version requirement beyond Spotify's own,
and can be selected on its own or together with `Play at 432 Hz`.

A second version of the same patch, **Ignore car repeat (log)**, does exactly the same and also
logs every repeat command it drops, so a car that still loops can be diagnosed:

```bash
adb logcat -c
adb logcat -s Spotify432Hz     # in the car, start a song, let it reach the end
```

Expected output, once per command the car sends:

```
Spotify432Hz: car repeat: ONE (ignored)
```

The value is the mode the controller asked for — `OFF`, `ONE`, `ALL` or `unknown mode`. Select
**either** `Ignore car repeat` **or** `Ignore car repeat (log)`, not both: they patch the same
method. The non-logging patch is the one to keep installed normally.

## Known limits

- Only local playback on this device is retuned. Spotify Connect / Cast sends audio to
  another device at its own pitch.
- The hook raises the AAudio buffer to at least 8192 frames (~186 ms) because a resampled
  stream underruns with Spotify's default two-burst buffer. That added latency is the price
  for glitch-free playback.
- Never install a Play Store update over a patched build: it replaces the APK and removes the
  hook.
