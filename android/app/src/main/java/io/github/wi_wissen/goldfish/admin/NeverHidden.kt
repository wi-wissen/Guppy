package io.github.wi_wissen.goldfish.admin

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.Settings
import android.webkit.WebView

/**
 * What Android needs to start and to be used. Makers put several functions into one package, so a clock or a browser may
 * be one of them: Android 11 to 15 do not even finish starting without the settings.
 */
class NeverHidden(private val context: Context) {
    private val packages = context.packageManager

    operator fun contains(packageName: String): Boolean = packageName in fixed() || isPartOfTheSystem(packageName)

    private fun fixed(): Set<String> = buildSet {
        add(context.packageName)
        add("com.android.settings")
        add("com.android.systemui")
        // From Android 10 on WebView is a package of its own; a manufacturer may still have put it into a browser.
        WebView.getCurrentWebViewPackage()?.let { add(it.packageName) }
        // The keyboard in use, for example to unlock the tablet.
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')?.let(::add)
        for (page in NEEDED) packages.queryIntentActivities(page, PackageManager.MATCH_ALL).mapTo(this) { it.activityInfo.packageName }
    }

    /** It runs all the time or under a number of Android's own, not as an app. */
    private fun isPartOfTheSystem(packageName: String): Boolean = try {
        packages.getApplicationInfo(packageName, 0).run { uid % USER < Process.FIRST_APPLICATION_UID || flags and ApplicationInfo.FLAG_PERSISTENT != 0 }
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private companion object {
        const val USER = 100_000

        /** Start screens, the settings, the questions about rights and installations. */
        val NEEDED = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_SECONDARY_HOME),
            Intent(Settings.ACTION_SETTINGS),
            Intent("android.content.pm.action.REQUEST_PERMISSIONS"),
            Intent("android.intent.action.MANAGE_APP_PERMISSIONS"),
            Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://any/app.apk"), "application/vnd.android.package-archive"),
        )
    }
}
