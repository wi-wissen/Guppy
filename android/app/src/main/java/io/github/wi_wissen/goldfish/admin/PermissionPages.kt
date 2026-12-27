package io.github.wi_wissen.goldfish.admin

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.util.Locale

/**
 * "Security & privacy", "Default apps" and the other pages that belong to Android's app for permissions, not to the
 * settings. That app also asks a pupil whether an app may use the camera, and those questions must stay.
 *
 * Since Android 14 it hides its windows from accessibility services: only the title is left. Its questions are titled
 * with the name of the app, its pages with a name of their own, so the titles tell them apart.
 */
class PermissionPages(
    /** A text of that app by its name in the resources, in the language of the tablet. */
    private val text: (String) -> String?,
    /** Titles of pages that are named in the manifest of that app only. */
    private val labels: () -> Set<String> = { emptySet() },
) {
    private var known: Pair<Locale, Set<String>>? = null

    fun titles(): Set<String> {
        val language = Locale.getDefault()
        known?.takeIf { it.first == language }?.let { return it.second }
        return (KEYS.mapNotNull(text).toSet() + labels() - setOfNotNull(text("app_name"))).also { known = language to it }
    }

    /**
     * Pages whose title this version of the app for permissions does not name. They stay open for pupils, so the admin
     * has to know. Android before 13 has no "Security & privacy".
     */
    fun missing(version: Int = Build.VERSION.SDK_INT): List<String> = buildList {
        add("default_apps")
        add("app_permissions")
        if (version >= Build.VERSION_CODES.TIRAMISU) add("safety_center_dashboard_page_title")
    }.filter { text(it).isNullOrBlank() }

    /** [content] is the app whose content Android shows of the window, null if it hides it. */
    fun isPage(title: String?, content: () -> String?): Boolean =
        title != null && title in titles() && content().let { it == null || it in PACKAGES }

    companion object {
        val PACKAGES = listOf("com.google.android.permissioncontroller", "com.android.permissioncontroller")
        private val KEYS = listOf(
            "safety_center_dashboard_page_title",
            "default_apps",
            "app_permission_manager",
            "app_permissions",
            "permission_usage_title",
            "permission_history_title",
            "unused_apps",
            "special_app_access",
        ) + listOf("home", "browser", "assistant", "dialer", "sms", "emergency", "call_redirection", "call_screening", "notes")
            .map { "role_${it}_label" } // one page for each kind of default app

        fun of(context: Context) = PermissionPages(
            { key -> PACKAGES.firstNotNullOfOrNull { textOf(context, it, key) } },
            { PACKAGES.flatMap { labelsOf(context, it) }.toSet() },
        )

        /** "Security & privacy" has a second page for the quick settings. */
        private fun labelsOf(context: Context, app: String): List<String> = try {
            context.packageManager.getPackageInfo(app, PackageManager.GET_ACTIVITIES).activities.orEmpty()
                .filter { ".safetycenter." in it.name }.map { it.loadLabel(context.packageManager).toString() }
        } catch (_: PackageManager.NameNotFoundException) {
            emptyList()
        }

        private fun textOf(context: Context, app: String, key: String): String? = try {
            val resources = context.packageManager.getResourcesForApplication(app)
            // Google's app has kept the original name in its resources.
            PACKAGES.firstNotNullOfOrNull { origin ->
                resources.getIdentifier(key, "string", origin).takeIf { it != 0 }?.let(resources::getString)
            }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }
}
