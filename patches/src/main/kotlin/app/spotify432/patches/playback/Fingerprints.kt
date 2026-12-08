package app.spotify432.patches.playback

import app.morphe.patcher.Fingerprint

/**
 * Matches Spotify's `MediaSessionCompat.Callback` implementation, the single class that
 * receives repeat commands from external controllers (car head units over AVRCP, Bluetooth
 * remotes, lock screens, Android Auto).
 *
 * The class and its package are obfuscated per release, and its name changes between
 * versions, so it is identified by what it is rather than where it lives: the only method
 * in the app named `onSetRepeatMode` that takes an int, returns void and overrides
 * `androidx.media3.session.legacy.MediaSessionCompat.Callback`.
 */
object CarRepeatCallbackFingerprint : Fingerprint(
    name = "onSetRepeatMode",
    superclass = "Landroidx/media3/session/legacy/MediaSessionCompat\$Callback;",
    returnType = "V",
    parameters = listOf("I")
)
