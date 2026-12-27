package io.github.wi_wissen.goldfish.admin

/**
 * Settings outside of Android's app for settings: Google's services, the keyboard, the telephone and others have pages
 * of their own. They are told by the name of the page. An app on the start screen may have settings, they are its own
 * and go with the reset.
 */
class SystemPages(
    private val isPartOfAndroid: (String) -> Boolean,
    private val isOnStartScreen: (String) -> Boolean,
    /** Apps that help somebody to see or operate the tablet, such as TalkBack. Their settings stay open. */
    private val aids: () -> Set<String>,
) {
    fun isSetting(app: String, page: String): Boolean = when {
        app in WHOLE_APPS -> true
        app in PermissionPages.PACKAGES -> PERMISSIONS.containsMatchIn(page) // from Android 14 on only their titles are known
        !NAME.containsMatchIn(page) -> false
        else -> isPartOfAndroid(app) && !isOnStartScreen(app) && app !in aids()
    }

    private companion object {
        /** Google's pages for adding an account, which a rule forbids anyway. */
        const val ACCOUNTS = "auth\\.uiflows"

        /** Updates of Android are up to the admin. */
        const val UPDATES = "gms\\.update\\."
        val NAME = Regex("settings|preference|$ACCOUNTS|$UPDATES", RegexOption.IGNORE_CASE)

        /** Not the questions of apps, which come from the same app. */
        val PERMISSIONS = Regex("ManagePermissions|DefaultApp|safetycenter|ReviewPermission|SpecialApp")

        /** Storage, wallpaper and other parts of Android with nothing in them for a pupil. */
        val WHOLE_APPS = setOf(
            "com.android.storagemanager",
            "com.google.android.apps.restore",
            "com.google.android.storagemanager",
            "com.android.wallpaper",
            "com.android.wallpaper.livepicker",
            "com.google.android.apps.wallpaper",
            "com.google.android.apps.wellbeing",
            "com.android.healthconnect.controller",
            "com.google.android.healthconnect.controller",
        )
    }
}

/**
 * "Blocked by your IT admin" belongs to Android's settings, but it is only a notice above the app somebody works in,
 * for example when Google Drive asks for an account. Leading away from it would throw them out of that app.
 *
 * It reports itself twice: as a dialog without a name of its own, and with its name, in either order and up to a
 * second apart (Android 11 and 16). So a dialog is judged only when its name had the time to come.
 */
class AdminNotice {
    enum class Page { NOTICE, SETTINGS, DIALOG }

    private var isLast = false

    /** For each page and window of the settings, in their order. [Page.DIALOG]: nobody knows yet, see [NAME_MS]. */
    fun judge(page: String): Page {
        val dialog = page.endsWith("AlertDialog")
        isLast = page.endsWith(".ActionDisabledByAdminDialog") || isLast && dialog
        return if (isLast) Page.NOTICE else if (dialog) Page.DIALOG else Page.SETTINGS
    }

    companion object {
        const val NAME_MS = 1_500L
    }
}
