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
/**
 * Matches `NowPlayingActivity.onResume`, where the 432/440 toggle chip is installed.
 *
 * The full-screen player is a separate activity in its own window, so a view added to
 * `SpotifyMainActivity` would sit behind it. onResume rather than onCreate because the
 * window and its decor view are ready by then; the helper re-attaches when it was detached.
 */
object NowPlayingActivityOnResumeFingerprint : Fingerprint(
    name = "onResume",
    definingClass = "Lcom/spotify/nowplaying/musicinstallation/NowPlayingActivity;",
    returnType = "V",
    parameters = emptyList()
)

/**
 * Matches `AudioDriver.<clinit>`, used only as a diagnostic: it proves whether the class is
 * loaded at all. Spotify's native AAudio renderer never uses the Java AudioTrack path.
 */
object AudioDriverStaticInitFingerprint : Fingerprint(
    name = "<clinit>",
    definingClass = "Lcom/spotify/playbacknative/AudioDriver;",
    returnType = "V",
    parameters = emptyList()
)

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
