package app.spotify432.patches.audio

import app.morphe.patcher.Fingerprint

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
 * Matches `AudioDriver.<clinit>`. This is the only Java-side hook the patch needs: it loads
 * `libaaudio432.so`, which finds Spotify's audio engine and its AAudio entry points at
 * runtime and retunes the stream itself. Spotify's renderer never goes through the Java
 * `AudioTrack` path on Android 17, so nothing is injected into `createAudioTrack`.
 */
object AudioDriverStaticInitFingerprint : Fingerprint(
    name = "<clinit>",
    definingClass = "Lcom/spotify/playbacknative/AudioDriver;",
    returnType = "V",
    parameters = emptyList()
)
