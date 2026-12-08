# Building / updating the 432 Hz Spotify APK

The shipped artifact is a **repackaged Spotify APK** that carries two things:

1. the Morphe patch bundle (`Play at 432 Hz`) which injects a call in
   `com.spotify.playbacknative.AudioDriver` and ships a helper dex, and
2. `lib/arm64-v8a/libaaudio432.so`, a native hook that makes Spotify's own AAudio stream
   play at A4 = 432 Hz (needed on Android 13+ / Spotify 9.1.86 on Android 17, where the
   Java `AudioTrack` path is never used).

Because of (2) the APK cannot be produced by Morphe alone — the library is added to the
APK after the patcher runs.

## What breaks when Spotify ships a new version

| Piece | Version-specific? | Breaks when |
| --- | --- | --- |
| `AudioDriverCreateAudioTrackFingerprint` (`PlayAt432HzPatch`) | yes | the obfuscator renames `createAudioTrack`, changes its signature or the `AudioRenderer.dispatchOnAudioTrackCreated` call. The patch then fails to match and Morphe reports the patch as failed. |
| `AudioDriverStaticInitFingerprint` (diagnostic only) | yes | same class gets renamed. |
| `NowPlayingActivityOnResumeFingerprint` (adds the 432/440 toggle chip) | yes | `NowPlayingActivity.onResume()` gets renamed, or the class stops hosting the full-screen player. Without it the APK still plays 432 Hz, it just has no toggle chip. |
| `COMPATIBILITY_SPOTIFY.targets` in `Constants.kt` | yes | always: it lists `9.1.86.2432`, so Morphe refuses any other version. |
| `native/aaudio432.c` | no* | *if Spotify changes its native audio engine, e.g. stops using Oboe/AAudio or renames `liborbit-jni-spotify.so`, or if a future Android removes `AAudioStream_setPlaybackParameters`. The hook logs `Oboe resolved AAudioStreamBuilder_openStream -> hooked` when it still works, and stays silent if it no longer matches. |
| APK signatures / keystore | no | re-sign every build with `signing/spotify432.jks` (gitignored, alias `spotify432`, store and key password `android`) so the new build updates over the old one without wiping app data. |

## Recipe for a new Spotify version

1. Get the stock APK (`com.spotify.music`, matching version and ABI set) and note the
   version string, e.g. `9.1.90.1234`.
2. Update `patches/src/main/kotlin/app/spotify432/patches/shared/Constants.kt`:
   `targets = listOf("9.1.90.1234")` (the constant is used by
   `compatibleWith(COMPATIBILITY_SPOTIFY)`).
3. Bump `version` in `gradle.properties` (e.g. `1.0.4`).
4. Refresh the bundle metadata so Morphe sees the new version:
   ```
   export GITHUB_ACTOR=SYNLiquify GITHUB_TOKEN=$(gh auth token)
   ./gradlew generatePatchesList        # updates patches-list.json
   ./gradlew :patches:buildAndroid      # MUST run last: writes patches/build/libs/patches-<v>.mpp with classes.dex
   ```
   Then edit `patches-bundle.json`: `version`, `download_url` (`.../releases/download/v<v>/patches-<v>.mpp`)
   and `created_at`, and copy the bundle to the repo root as `Spotify-432Hz-<v>.mpp`.
5. Patch the APK with Morphe's own patcher (the harness in `.work/harness` does exactly
   what Morphe does):
   ```
   ./gradlew -p .work/harness run --args="<stock.apk> patches/build/libs/patches-<v>.mpp .work/out/patched-hook-raw.apk .work/patcher-temp"
   ```
   A `FAIL` here means the fingerprint no longer matches — inspect `AudioDriver` with
   baksmali and update `Fingerprints.kt`.
6. Rebuild and inject the native library, align and sign:
   ```
   NDK=<path-to-ndk> native/build.sh          # writes .work/hook/libaaudio432.so
   native/package-apk.sh                      # jar-adds the .so, zipalign, apksigner
   ```
7. Install over the old build (`adb install -r ...`) and confirm on device:
   ```
   adb logcat -d -s AAudio432
   ```
   Expected: `patched 1 dlsym GOT slot(s)`, `pitch applied: ratio 0.9818182 ... rc=0`,
   `stream reports pitch=0.9818182 speed=1.000`, and no `HF underrun` in `logcat`.
8. Publish a release tagged `v<v>` with `patches-<v>.mpp`, `patches-bundle.json`,
   `patches-list.json` and the APK.

## The 432/440 toggle

The patched APK shows a small `432` / `440` chip in the bottom-left corner of the now-playing
screen — just above the Lyrics sheet, next to the queue/device icon (40 dp from the left,
67 dp from the bottom, 11 sp text). It is added to the player window's `DecorView`, so it
draws over Spotify's own content, and it re-attaches whenever the player window is rebuilt.
Tapping it retunes the stream that is playing
right now through `libaaudio432.so` (JNI `setPitchNative`) — no restart, no re-pause — and
flips the label. The choice is stored as a marker file,
`Android/data/com.spotify.music/files/a4_440` (`createNewFile` = 440 Hz, deleted = 432 Hz),
so the next launch starts in the same mode. `AudioDriver`'s static initializer calls
`Audio432Hz.loadState()` at startup, which reads the marker before the first stream opens.

`libaaudio432.so` is `arm64-v8a` only, so the toggle and the pitch hook need a 64-bit device.

## Notes

- Never install a Play Store update over this build — it replaces the APK and the hook is
  gone. Reinstall this APK (or a newer build) instead.
- The pitch is applied per stream, so pausing, changing output device (Bluetooth/wired) or
  resuming re-arms it automatically; the hook re-applies on every `openStream`.
- `AAudioStream_setPlaybackParameters` needs Android 13+ (API 37 for the pitch field). On
  older devices the setter is missing and the hook logs
  `AAudioStream_setPlaybackParameters not exported by libaaudio`, leaving playback untouched.
- The buffer is raised to at least 8192 frames (~186 ms) because a resampled (pitched)
  stream underruns with Spotify's default two-burst buffer; that added latency is the
  price for glitch-free playback.
