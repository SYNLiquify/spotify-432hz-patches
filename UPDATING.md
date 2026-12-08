# Building / updating the 432 Hz Spotify APK

The shipped artifact is **one Morphe patch bundle** (`Play at 432 Hz`). It carries everything:

1. the bytecode patches that inject a call in `com.spotify.playbacknative.AudioDriver` and
   add the in-player 432/440 chip, plus a helper dex, and
2. `libaaudio432.so`, a native hook that makes Spotify's own AAudio stream play at
   A4 = 432 Hz. The patch writes it into the patched APK as `lib/arm64-v8a/libaaudio432.so`
   (`resourceFile("lib/arm64-v8a/libaaudio432.so", false)`), so Morphe Manager produces the
   finished APK on its own: no custom APK to download and no post-processing step.

Supported Spotify versions: **9.2.8.2978**, **9.2.6.2785**, **9.2.4.2659** and
**9.2.4.2644** — the three versions the community bundles offer (9.2.6.2785 and 9.2.4.2659
from KazeXor, 9.2.4.2644 from Spicetify) plus the newest Spotify build. All four were played
on a Pixel 10 Pro XL / Android 17 (`pitch applied … rc=0`, chip in
`revised_template_overlay_footer`, toggle retuned the live stream both ways), and 9.2.4.2644
also patches cleanly with all eight Spicetify patches in one run. Older versions such as
9.1.86.2432 are no longer targeted. Never install a Play Store update over a patched build.

## What breaks when Spotify ships a new version

| Piece | Version-specific? | Breaks when |
| --- | --- | --- |
| `AudioDriverStaticInitFingerprint` (`PlayAt432HzPatch`) | yes | `AudioDriver.<clinit>` is the single Java-side hook: it calls `Audio432Hz.noteLoaded()`, which loads `libaaudio432.so` and re-applies the saved state. If the class is renamed the injection fails and Morphe reports the patch as failed; nothing else on the Java side is touched. There is deliberately no `createAudioTrack` injection — Spotify never uses that renderer on Android 17, and 9.2.6's changed `mAudioTrack` adapter type made it crash with a `VerifyError`. |
| `NowPlayingActivityOnResumeFingerprint` (adds the 432/440 toggle chip) | yes | `NowPlayingActivity.onResume()` gets renamed, or the class stops hosting the full-screen player. Without it the APK still plays 432 Hz, it just has no toggle chip. |
| `com.spotify.music:id/revised_template_overlay_footer` (the row the chip is added to) | yes | Spotify renames the player's bottom button row. The lookup then returns null and the chip is simply not shown; playback and the rest of the player are unaffected. |
| `COMPATIBILITY_SPOTIFY.targets` in `Constants.kt` | yes | always: it lists the supported versions (`9.2.4.2644`, `9.2.4.2659`, `9.2.6.2785`, `9.2.8.2978`), so Morphe refuses any other version. Adding a version only means adding it to this list *after* the fingerprints match it — the patch either applies to the whole APK or Morphe reports a failure, so a wrong entry breaks patching for that version instead of producing a half-patched build. |
| `native/aaudio432.c` | mostly no* | *the module is found through the process's loaded-module list and the `dlsym` slot through its dynamic relocations, so no path or offset is hardcoded — but the engine is still matched by the name `liborbit-jni-spotify.so`, and a future Android could drop `AAudioStream_setPlaybackParameters`. The hook logs `Oboe resolved AAudioStreamBuilder_openStream -> hooked` when it still works, and stays silent if it no longer matches. |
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
6. Check that a *community* bundle still combines with this patch on the same version, if one
   targets it — the harness accepts a comma-separated list of bundles:
   ```
   ./gradlew -p .work/harness run --args="<stock.apk> \"<our.mpp>,<other.mpp>\" .work/out/combined.apk .work/patcher-temp2"
   ```
   Every patch must print `OK:`. A `FAIL` there means the other bundle or this one needs a
   fingerprint fix before that combination is advertised in the README.
7. Rebuild the native library, embed it in the patch bundle, align and sign:
   ```
   NDK=<path-to-ndk> native/build.sh                                 # .work/hook/libaaudio432.so
   cp .work/hook/libaaudio432.so patches/src/main/resources/         # shipped inside the bundle
   ./gradlew :patches:buildAndroid                                   # rebuild the bundle with it
   native/package-apk.sh                                             # zipalign + apksigner
   ```
   The next patch run writes the library into the APK by itself; `package-apk.sh` only adds
   it when it is missing (old bundles).
8. Install over the old build (`adb install -r ...`) and confirm on device:
   ```
   adb logcat -d -s AAudio432
   ```
   Expected: `patched 1 dlsym GOT slot(s)`, `pitch applied: ratio 0.9818182 ... rc=0`,
   `stream reports pitch=0.9818182 speed=1.000`, and no `HF underrun` in `logcat`.
9. Publish a release tagged `v<v>` with `patches-<v>.mpp`, `patches-bundle.json`,
   `patches-list.json`, `README.md` and `UPDATING.md`. Patches only: never attach a patched
   APK, the signed APKs from `native/package-apk.sh` are local test artifacts and must not be
   published.

## The 432/440 toggle

The patched APK adds a small `432` / `440` label to the now-playing screen's bottom button
row — `com.spotify.music:id/revised_template_overlay_footer`, the row that holds the
device/connect icon on the left and the share and queue icons on the right. The label is a
child of that row, so it draws and scrolls with Spotify's own buttons instead of floating
over the lyrics and recommendation cards, and it matches them: plain white
`sans-serif-medium` text at 20 sp (measured just under the 24 dp icons), no background and
no elevation — so no Android ripple or glow, which looked wrong on a text label — 56 dp in
from the row's start (just right of the 48 dp device icon) and vertically centred on the
share/queue icon line.

`PitchToggle$Touch` handles the press instead of the default click: the label dims to 55 %
while it is held and toggles on release, the way Spotify's own controls react. It consumes
the gesture, so a press on the chip can never reach the `video_surface` frame that Spotify
lays under the player controls — that surface treats a tap as "show/hide the controls",
which looked like the beat-reactive video jumping to full screen.

Tapping it retunes the stream that is playing right now through `libaaudio432.so` (JNI
`setPitchNative`) — no restart, no re-pause — and flips the label. The choice is stored as a
marker file, `Android/data/com.spotify.music/files/a4_440` (`createNewFile` = 440 Hz,
deleted = 432 Hz), so the next launch starts in the same mode. `AudioDriver`'s static
initializer calls `Audio432Hz.loadState()` at startup, which reads the marker before the
first stream opens.

`PitchToggle.install()` is injected at `NowPlayingActivity.onResume()`. It finds the row by
resource *name*, adds the chip and retries quietly for about six seconds while the player
finishes inflating (`PitchToggle$Retry`), then pins the position with `PitchToggle$Place`.
The row is a plain `ViewGroup` inside the player's `ScrollView`, so the helper adds the chip
with `addView(View)` — `generateDefaultLayoutParams()` is `protected` and cannot be called
from another class — and then adjusts the params it gets back.

`libaaudio432.so` is `arm64-v8a` only, so the toggle and the pitch hook need a 64-bit device.

## Notes

- Going *down* to an older patched version needs a full `pm uninstall`: a newer build's data
  blocks the downgrade (`INSTALL_FAILED_VERSION_DOWNGRADE`), `-d`, an installer session with a
  downgrade request and even `pm uninstall -k` all fail, and the uninstall clears Spotify's
  data, so the account has to log in again. Going up keeps everything.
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
