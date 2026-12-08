# Spotify 432 Hz — Morphe patch

Retunes Spotify's playback to A4 = 432 Hz (−31.8 cents, tempo unchanged) and adds a small
`432` / `440` toggle to the now-playing screen that retunes the stream that is already
playing and remembers the choice across restarts.

Everything ships **inside the patch bundle**: patching and signing in Morphe Manager is all
you need. There is no separate repackaged APK to download.

- Patch bundle: `patches/build/libs/patches-<version>.mpp` (also published as a release asset)
- Target app: `com.spotify.music` **9.1.86.2432** or **9.2.6.2785** (universal APK)
- Build/update notes for maintainers: [UPDATING.md](UPDATING.md)

## Will it work on my phone?

The pitch needs a native AAudio hook, which the patch writes into the APK as
`lib/arm64-v8a/libaaudio432.so`. That gives two hard requirements, plus the app version.

| Requirement | Why |
| --- | --- |
| **Android 17 (API 37) or later** | The hook calls `AAudioStream_setPlaybackParameters` with a `pitch` field. AAudio exists since Android 8.0, but that function was introduced in API 37. On older versions the hook stays silent and playback is untouched. |
| **arm64-v8a CPU** | Only `lib/arm64-v8a` is built and injected. The app still runs on 32-bit / x86 devices, but the toggle then only changes the label. |
| **Spotify 9.1.86.2432 or 9.2.6.2785, sideloaded** | Obfuscated class names change between releases, so the patch is pinned to the versions that have been checked. Play Store updates replace the patched build and the hook is gone. |
| No root needed | The hook runs inside Spotify's own process. |

What that means in practice, by Android version:

| Android | Renderer Spotify uses | 432 Hz | `432`/`440` toggle |
| --- | --- | --- | --- |
| 17+ (API 37), arm64 | Oboe → AAudio | works (verified on Pixel 10 Pro XL) | live retune |
| 13–16 (API 33–36), arm64 | Oboe → AAudio, no pitch API | no path — Spotify never creates the Java `AudioTrack` the legacy patch can reach | label only |
| 8.0–12L (API 26–32), arm64 | Java `AudioTrack` on some devices | pitch is set at stream creation (always 432) | no live retune |
| 7.0–7.1 (API 24–25) | OpenSL ES / Java `AudioTrack` | same as above | no live retune |
| below 7.0 | — | APK does not install (`minSdk 24`) | — |

Verified so far: Pixel 10 Pro XL on Android 17 with Spotify **9.1.86.2432** and **9.2.6.2785**
(pitch applied, chip present, toggle retunes the live stream both ways).

Devices expected to qualify today are the arm64 ones on Android 17: Pixel 6 through 10a
(plus Pixel Fold/Tablet), Samsung One UI 9 (S23/S24/S25/S26, Z Fold/Flip 5–8, recent A
series), OnePlus/OPPO/Realme on ColorOS 17, Xiaomi on HyperOS 4, vivo/iQOO on OriginOS 7,
Nothing OS 5, Motorola Hello UI, Honor. An x86_64 Android 17 emulator would need an
x86_64 build of the hook first (`native/build.sh`).

## Install

1. Install [Morphe Manager](https://morphe.software/).
2. Add this repository as a patch source (or import `patches-<version>.mpp` from a release).
3. Select **Play at 432 Hz**, pick your own Spotify APK (**9.1.86.2432** or **9.2.6.2785**),
   patch, install.
4. Uninstalling the Play Store build first is required once: the patched APK is signed with a
   different key. Turn off Play Store auto-updates for Spotify afterwards.

## Test it on your device

You need `adb` (or a logcat reader app on the phone, filtering the tag `AAudio432`). Keep
Spotify in the foreground while testing.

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
| `loading: hooking Oboe AAudio lookup` but no `patched 1 dlsym GOT slot(s)` | Spotify's engine changed (`liborbit-jni-spotify.so` no longer resolves AAudio through `dlsym`). |
| `AAudioStream_setPlaybackParameters not exported by libaaudio` | Android 16 or older — there is no pitch API to call. |
| `setPlaybackParameters failed: rc=-…` | The device's audio stack refused pitch on that stream (offloaded/MMAP streams are the usual cause). Paste the full log — the stream mode line above it tells which path was used. |
| Pitch applied, sound has dropouts | The buffer bump did not stick; report the `stream:` line (`burst`/`capacity`/`buffer`) together with the device model. |
| Toggle logs but the pitch does not change | The stream may have been reopened; check for a new `pitch applied` line, and that only **one** Spotify instance is running. |

Please report results in an issue with: phone model, Android version and SDK, Spotify
version, the `adb shell getprop ro.product.cpu.abilist` output, and the full `AAudio432` log.

## Known limits

- Only local playback on this device is retuned. Spotify Connect / Cast sends audio to
  another device at its own pitch.
- The blend of stream changes (pause, track change, Bluetooth or USB route change) reopens
  the stream; the hook re-applies the current value on every `openStream`.
- The hook raises the AAudio buffer to at least 8192 frames (~186 ms) because a resampled
  stream underruns with Spotify's default two-burst buffer. That added latency is the price
  for glitch-free playback.
- Never install a Play Store update over a patched build: it replaces the APK and removes the
  hook.
