package app.spotify432.patches.shared

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

object Constants {
    val COMPATIBILITY_SPOTIFY = Compatibility(
        name = "Spotify",
        packageName = "com.spotify.music",
        apkFileType = ApkFileType.APK,
        // Spotify brand green, used as the icon background in Morphe Manager.
        appIconColor = 0x1DB954,
        targets = listOf(
            AppTarget(
                version = "9.1.86.2432"
            ),
            AppTarget(
                version = "9.2.4.2644"
            ),
            AppTarget(
                version = "9.2.6.2785"
            ),
            AppTarget(
                version = "9.2.8.2978"
            )
        )
    )
}
