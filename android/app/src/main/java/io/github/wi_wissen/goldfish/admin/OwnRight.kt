package io.github.wi_wissen.goldfish.admin

/**
 * What Guppy as device owner may set for itself, and nothing else: rights Android keeps as an app-op. Over USB the
 * shell sets the first two; after a setup with a QR code there is no shell.
 *
 * [PICTURE] does not make anybody visible in secret: without the accessibility service, which shows "Fernansicht
 * aktiv", no picture leaves the tablet (see `ScreenFeed`).
 */
enum class OwnRight(val op: String) {
    /** The recording of the screen starts without Android's question. */
    PICTURE("android:project_media"),

    /** The reset deletes downloads and photos. */
    FILES("android:manage_external_storage"),

    /** The size of the text. */
    SETTINGS("android:write_settings"),
}
