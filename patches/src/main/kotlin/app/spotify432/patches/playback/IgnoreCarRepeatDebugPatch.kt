package app.spotify432.patches.playback

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
import app.spotify432.patches.shared.Constants.COMPATIBILITY_SPOTIFY

/**
 * [ignoreCarRepeatPatch] plus a log line for every repeat command that reaches Spotify's
 * media session, so a car that still loops can be diagnosed on the device:
 *
 * ```bash
 * adb logcat -s Spotify432Hz
 * ```
 *
 * Every command is logged before it is dropped, with the value the controller sent
 * (`OFF`, `ONE`, `ALL` or `unknown mode`). Select this **instead of** `Ignore car repeat`:
 * both patch the same method, and running only this one keeps the log and the fix together.
 *
 * The log call adds `android.util.Log.i` to the patched class. Modified classes are written
 * to a new dex by the patcher, so this does not touch the method-reference budget of the
 * class's original dex (9.2.6.2785's classes3.dex is already at 65536 of 65536).
 */
@Suppress("unused")
val ignoreCarRepeatDebugPatch = patch(
    name = "Ignore car repeat (log)",
    description = "Ignore car repeat, plus a log line for every repeat command that arrives " +
        "from an external controller (car head unit, Bluetooth remote, lock screen). Use this " +
        "one instead of Ignore car repeat when you want to capture `adb logcat -s Spotify432Hz` " +
        "in the car: each command is logged as OFF, ONE, ALL or unknown mode and then ignored, " +
        "exactly like the non-logging patch. The in-app loop button keeps working.",
    default = false
) {
    compatibleWith(COMPATIBILITY_SPOTIFY)

    execute {
        CarRepeatCallbackFingerprint.method.addInstructions(
            0,
            """
                const-string v0, "Spotify432Hz"
                const/4 v1, 0x1
                if-eq p1, v1, :repeat_one
                const/4 v1, 0x2
                if-eq p1, v1, :repeat_all
                if-eqz p1, :repeat_other
                const-string v1, "car repeat: OFF (ignored)"
                goto :log
                :repeat_one
                const-string v1, "car repeat: ONE (ignored)"
                goto :log
                :repeat_all
                const-string v1, "car repeat: ALL (ignored)"
                goto :log
                :repeat_other
                const-string v1, "car repeat: unknown mode (ignored)"
                :log
                invoke-static {v0, v1}, Landroid/util/Log;->i(Ljava/lang/String;Ljava/lang/String;)I
                return-void
            """.trimIndent()
        )
    }
}
