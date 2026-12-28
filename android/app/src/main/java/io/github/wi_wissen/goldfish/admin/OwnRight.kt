package io.github.wi_wissen.goldfish.admin

import android.os.Build

/**
 * What Guppy as device owner may set for itself, and nothing else: rights Android keeps as an app-op. Over USB the
 * shell sets the first two; after a setup with a QR code there is no shell.
 *
 * [PICTURE] does not make anybody visible in secret: no picture leaves the tablet while "Fernansicht aktiv" is not to
 * be seen on it (see `ScreenFeed`).
 */
enum class OwnRight(val op: String, private val from: Int = 0) {
    /** The recording of the screen starts without Android's question. */
    PICTURE("android:project_media"),

    /** The reset deletes downloads and photos. */
    FILES("android:manage_external_storage"),

    /** The size of the text. */
    SETTINGS("android:write_settings"),

    /** "Fernansicht aktiv" and what else stands above every app, also without the accessibility service. */
    WINDOWS("android:system_alert_window"),

    /** The page in front, where Android refuses to suspend the settings. What is done with it, and what not: [SettingsWatch]. */
    PAGE_IN_FRONT("android:get_usage_stats", Build.VERSION_CODES.VANILLA_ICE_CREAM);

    companion object {
        fun wanted(version: Int = Build.VERSION.SDK_INT): List<OwnRight> = entries.filter { version >= it.from }
    }
}
