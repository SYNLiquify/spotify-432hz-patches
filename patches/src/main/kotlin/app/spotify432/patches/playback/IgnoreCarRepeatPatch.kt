package app.spotify432.patches.playback

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
import app.spotify432.patches.shared.Constants.COMPATIBILITY_SPOTIFY

/**
 * Some car head units (Ford SYNC is the one this was written for) send an AVRCP "repeat
 * single track" command when playback starts, and keep re-sending it while the phone is
 * connected. Spotify follows it, so a song started from search — whose context is a single
 * track plus Spotify's suggestions — repeats forever and the in-app loop button cannot get
 * out of it: the car turns repeat straight back on.
 *
 * Spotify's only entry point for those commands is its `MediaSessionCompat.Callback`
 * implementation, `onSetRepeatMode(int)`. Ignoring that one method means the car can no
 * longer change repeat at all, while the in-app loop button (which talks to the player
 * directly, not through the media session) keeps working. Nothing is logged: Spotify's
 * classes2.dex is at 65533 of the 65536 method references a dex can hold, and adding a
 * `Log.d` call there can overflow it.
 */
@Suppress("unused")
val ignoreCarRepeatPatch = patch(
    name = "Ignore car repeat",
    description = "Stops car head units from switching repeat on. Some cars (Ford SYNC and " +
        "similar) send an AVRCP repeat command when playback starts and keep repeating it, so " +
        "a song played from search loops forever and the loop button in the player cannot turn " +
        "it off. This patch ignores repeat changes that arrive from external controllers — the " +
        "car, Bluetooth remotes, the lock screen — while the loop button inside Spotify still " +
        "works as before. Useful when you want a search result and its " +
        "suggestions to keep playing in the car instead of repeating one song.",
    default = false
) {
    compatibleWith(COMPATIBILITY_SPOTIFY)

    execute {
        CarRepeatCallbackFingerprint.method.addInstructions(0, "return-void")
    }
}
