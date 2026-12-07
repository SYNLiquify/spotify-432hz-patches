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
        "Spotify's playback track. Tempo and speed are not changed.",
    default = false
) {
    compatibleWith(COMPATIBILITY_SPOTIFY)

    // Merged into the app as an extra dex before the patch below runs.
    extendWith("audio432hz.mpe")

    execute {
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
