package app.spotify432.patches.audio

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import app.spotify432.patches.shared.Constants
import app.spotify432.patches.shared.Constants.COMPATIBILITY_SPOTIFY

/**
 * 432/440 as an IEEE 754 single precision constant (0.9818182f) lives in the extension
 * class `app.spotify432.Audio432Hz`.
 *
 * The toggle code cannot be inlined here: Spotify's classes2.dex already uses 65533 of the
 * 65536 method references a dex can hold, and the inline version needs four new references
 * (`PlaybackParams` constructor, `setSpeed`, `setPitch` and `AudioTrack.setPlaybackParams`).
 * A single call to the extension class needs only one.
 */
@Suppress("unused")
val playAt432HzPatch = patch(
    name = "Play at 432 Hz",
    description = "A speciality patch that can be used along side other community patches, " +
        "Detunes playback to A4 = 432 Hz (about -32 cents) without changing tempo. " +
        "Spotify's own AAudio stream is retuned through a native hook that ships in this " +
        "patch: at runtime it locates Spotify's audio engine, patches its dlsym slot and " +
        "intercepts the AAudio stream, so no fixed offsets, class names or library paths are " +
        "baked in. Adds a small 432 / 440 toggle to the now-playing screen that retunes the " +
        "playing stream immediately and remembers the choice across restarts. Requires " +
        "Android 17 (API 37) or later on an arm64 device.",
    default = false
) {
    compatibleWith(COMPATIBILITY_SPOTIFY)

    // Merged into the app as an extra dex before the patch below runs.
    extendWith("audio432hz.mpe")

    execute {
        // Morphe can write any entry of the APK, so the AAudio hook travels inside this patch
        // bundle instead of being glued on after patching. Patching and signing in Morphe
        // Manager is all a user needs: no custom APK, no separate packaging step.
        // Spotify does not set android:extractNativeLibs, so the platform extracts libraries
        // from the APK at install time and the entry does not need to be aligned.
        val hook = Constants::class.java.classLoader.getResourceAsStream("libaaudio432.so")
            ?: error("libaaudio432.so is missing from the patch bundle")
        resourceFile("lib/arm64-v8a/libaaudio432.so", false).outputStream().use { hook.copyTo(it) }

        // In-player toggle: installs the 432/440 chip on the now-playing screen.
        NowPlayingActivityOnResumeFingerprint.method.addInstructions(
            0,
            "invoke-static {p0}, Lapp/spotify432/PitchToggle;->install(Landroid/app/Activity;)V"
        )

        // Loads libaaudio432.so as soon as Spotify's playback bridge initialises. The library
        // finds the engine and the AAudio entry points itself, so this is the only hook point
        // the patch needs on the Java side.
        AudioDriverStaticInitFingerprint.method.addInstructions(
            0,
            "invoke-static {}, Lapp/spotify432/Audio432Hz;->noteLoaded()V"
        )
    }
}
