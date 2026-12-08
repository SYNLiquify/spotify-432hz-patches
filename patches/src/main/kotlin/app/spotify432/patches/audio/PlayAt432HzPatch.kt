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
 * The pitch code cannot be inlined here: Spotify's classes2.dex already uses 65533 of the
 * 65536 method references a dex can hold, and the inline version needs four new references
 * (PlaybackParams constructor, setSpeed, setPitch and AudioTrack.setPlaybackParams).
 * A single call to the extension class needs only one.
 */
@Suppress("unused")
val playAt432HzPatch = patch(
    name = "Play at 432 Hz",
    description = "Detunes playback to A4 = 432 Hz (about -32 cents) without changing tempo. " +
        "Adds a small 432 / 440 toggle to the now-playing screen that retunes the playing " +
        "stream immediately and remembers the choice across restarts. Retuning goes through a " +
        "native AAudio hook this patch writes into the APK, so it needs Android 17 (API 37) or " +
        "later on an arm64 device; on older versions the hook stays silent, and the legacy Java " +
        "AudioTrack path is set to 432 Hz at stream creation instead.",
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
        // The bundle's own class loader is the one that can see the .so next to the classes.
        // (Inside a patch body javaClass is the patcher's PatchDefinition, not this bundle.)
        val hook = Constants::class.java.classLoader.getResourceAsStream("libaaudio432.so")
            ?: error("libaaudio432.so is missing from the patch bundle")
        resourceFile("lib/arm64-v8a/libaaudio432.so", false).outputStream().use { hook.copyTo(it) }

        // In-player toggle: installs the 432/440 chip on the now-playing screen.
        NowPlayingActivityOnResumeFingerprint.method.addInstructions(
            0,
            "invoke-static {p0}, Lapp/spotify432/PitchToggle;->install(Landroid/app/Activity;)V"
        )

        // Diagnostic: log once when AudioDriver is loaded at all. Spotify on AAudio never
        // creates the Java AudioTrack this class wraps, so this line is expected to be absent.
        AudioDriverStaticInitFingerprint.method.addInstructions(
            0,
            "invoke-static {}, Lapp/spotify432/Audio432Hz;->noteLoaded()V"
        )

        // Index of the final return-void, which runs once the AudioTrack is initialized.
        val insertIndex = AudioDriverCreateAudioTrackFingerprint.instructionMatches.last().index

        // 9.1.86 and 9.2.6 keep the same method but not the same field types, and a typed
        // iget-object that disagrees with the app makes ART reject the whole class
        // (VerifyError). Pass the driver as an Object instead and let the helper read the
        // adapter reflectively, so one patch fits every supported version.
        AudioDriverCreateAudioTrackFingerprint.method.addInstructions(
            insertIndex,
            """
                invoke-static {p0}, Lapp/spotify432/Audio432Hz;->applyDriver(Ljava/lang/Object;)V
            """
        )
    }
}
