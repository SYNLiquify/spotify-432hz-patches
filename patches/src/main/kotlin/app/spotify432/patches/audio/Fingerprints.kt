package app.spotify432.patches.audio

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

/**
 * Matches `AudioDriver.createAudioTrack()` in Spotify's playback bridge.
 *
 * The method creates the Java `AudioTrack` used for playback and only reaches its final
 * `return-void` after the track passed its initialization check and was stored in
 * `mAudioTrack`. The last filter is that `return-void`, which is where the pitch is applied.
 *
 * `AudioRenderer.dispatchOnAudioTrackCreated` is the last call `createAudioTrack` makes, and it
 * is the only method of this class that calls it. Without that filter the fingerprint also
 * matches `checkUnderrun`, `destroyAudioTrack` and `stopPlaybackAtTrackEnd`, which all read
 * `mAudioTrack` too, and the patcher would insert the pitch into whichever comes first.
 */
object AudioDriverCreateAudioTrackFingerprint : Fingerprint(
    definingClass = "Lcom/spotify/playbacknative/AudioDriver;",
    accessFlags = listOf(AccessFlags.PRIVATE),
    returnType = "V",
    parameters = emptyList(),
    filters = listOf(
        methodCall(
            definingClass = "Lcom/spotify/playbacknative/AudioTrackAdapterImpl;",
            name = "getAudioTrack"
        ),
        methodCall(
            definingClass = "Lcom/spotify/playbacknative/AudioRenderer;",
            name = "dispatchOnAudioTrackCreated"
        ),
        opcode(Opcode.RETURN_VOID)
    )
)
