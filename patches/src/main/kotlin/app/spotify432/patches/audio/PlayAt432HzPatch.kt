package app.spotify432.patches.audio

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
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
    description = "Detunes playback to A4 = 432 Hz (about -32 cents) by setting the pitch of " +
        "Spotify's Java playback track. Tempo and speed are not changed. Only works when Spotify " +
        "uses its Java AudioTrack renderer; on devices where Spotify plays through the native " +
        "AAudio/Oboe renderer (Android 13+, and Spotify 9.1.86 on Android 17) this patch has no " +
        "effect - install the ready-made 432 Hz APK from the same release instead. The " +
        "repackaged APK also adds an in-player A4 432 / A4 440 toggle button that retunes the " +
        "playing stream immediately and remembers the choice across restarts.",
    default = false
) {
    compatibleWith(COMPATIBILITY_SPOTIFY)

    // Merged into the app as an extra dex before the patch below runs.
    extendWith("audio432hz.mpe")

    execute {
        // In-player toggle: installs the "A4 432 / A4 440" button on the player screen.
        SpotifyMainActivityOnResumeFingerprint.method.addInstructions(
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

        AudioDriverCreateAudioTrackFingerprint.method.addInstructions(
            insertIndex,
            """
                iget-object t0, p0, Lcom/spotify/playbacknative/AudioDriver;->mAudioTrack:Lcom/spotify/playbacknative/AudioTrackAdapterImpl;
                invoke-virtual {t0}, Lcom/spotify/playbacknative/AudioTrackAdapterImpl;->getAudioTrack()Landroid/media/AudioTrack;
                move-result-object t0
                invoke-static {t0}, Lapp/spotify432/Audio432Hz;->apply(Landroid/media/AudioTrack;)V
            """
        )
    }
}
