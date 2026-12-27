package io.github.wi_wissen.goldfish.apps

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.Settings
import android.util.Log
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.graphics.asImageBitmap
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.look.AppIcons
import io.github.wi_wissen.goldfish.ui.NoticeApp
import java.text.Collator

/** One app on the start screen. */
class LaunchableApp(val packageName: String, val label: String, val icon: Drawable)

/** The installed apps as pupils see them. */
class AppCatalog(
    private val context: Context,
    /** Android's file app where "Meine Dateien" opens it: one sign for files is enough. */
    private val behindOurs: () -> String? = { null },
) {
    private val packages = context.packageManager

    fun isInstalled(packageName: String): Boolean = try {
        packages.getApplicationInfo(packageName, 0).enabled
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /**
     * The apps for the start screen, by name. [first] stand in front in their own order; with
     * [only] there is nothing else.
     */
    fun startApps(first: List<String>, only: Boolean): List<LaunchableApp> {
        val names = if (only) first else (first + offered())
        val apps = (names.distinct() - setOf(behindOurs().orEmpty(), context.packageName)).mapNotNull(::load)
        val (leading, others) = apps.partition { it.packageName in first }
        val collator = Collator.getInstance()
        return leading + others.sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    /** What a kiosk can be limited to. "Meine Dateien" stands under the name of this app, where there are drives. */
    fun kioskApps(first: List<String>, files: Boolean): List<LaunchableApp> {
        val own = LaunchableApp(context.packageName, context.getString(R.string.files_title), context.applicationInfo.loadIcon(packages))
        return listOfNotNull(own.takeIf { files }) + startApps(first, only = false)
    }

    /**
     * What the start screen offers is what a pupil can leave something in, so the reset empties
     * the same list, and every browser.
     */
    fun emptiedPackages(): List<String> = (browsers() + offered()).distinct()

    fun browsers(): List<String> = query(
        Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org")).addCategory(Intent.CATEGORY_BROWSABLE),
    ).filter { it !in notOffered }

    fun isOffered(packageName: String): Boolean = packageName in offered()

    private fun offered(): List<String> =
        query(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)).filter { it !in hidden() }

    /** The settings, the app store and the keyboard are not for pupils and must not be emptied. */
    fun settingsPackage(): String =
        packages.resolveActivity(Intent(Settings.ACTION_SETTINGS), 0)?.activityInfo?.packageName ?: "com.android.settings"

    /** Every app that can be a start screen, also only on a monitor. */
    fun homeScreens(): Set<String> = listOf(Intent.CATEGORY_HOME, Intent.CATEGORY_SECONDARY_HOME)
        .flatMap { query(Intent(Intent.ACTION_MAIN).addCategory(it)) }.toSet()

    private fun hidden(): Set<String> = buildSet {
        addAll(notOffered)
        add(settingsPackage())
        context.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.forEach { add(it.packageName) }
        addAll(homeScreens())
    }

    private val notOffered = setOf(
        context.packageName,
        "com.android.settings",
        "com.android.vending",
        "com.google.android.gms",
        "com.google.android.setupwizard",
        "com.android.stk",
    )

    private fun query(intent: Intent): List<String> =
        packages.queryIntentActivities(intent, PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.distinct()

    private fun load(packageName: String): LaunchableApp? = try {
        if (packages.getLaunchIntentForPackage(packageName) == null) {
            null
        } else {
            val info = packages.getApplicationInfo(packageName, 0)
            LaunchableApp(packageName, info.loadLabel(packages).toString(), info.loadIcon(packages))
        }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /** The app a notification comes from. */
    fun noticeApp(packageName: String): NoticeApp = load(packageName)
        ?.let { NoticeApp(it.label, AppIcons(context, NOTICE_ICON).of(it.packageName, it.icon).icon.asImageBitmap()) } ?: NoticeApp(packageName, null)

    /** Whoever can set an alarm or a timer: without the right to notify they would stay silent. */
    fun clocks(): Set<String> = listOf(AlarmClock.ACTION_SET_ALARM, AlarmClock.ACTION_SET_TIMER).flatMap { query(Intent(it)) }.toSet()

    /** The telephone, a clock of the maker. */
    fun isPartOfAndroid(packageName: String): Boolean = try {
        packages.getApplicationInfo(packageName, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** Every app that has a start page, also those that are not offered. */
    fun allApps(): List<String> = query(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)).filter { it != context.packageName }

    fun open(packageName: String, options: Bundle? = null): Boolean =
        packages.getLaunchIntentForPackage(packageName)?.let { start(it, options) } ?: false

    fun openPage(url: String, options: Bundle? = null): Boolean = start(Intent(Intent.ACTION_VIEW, Uri.parse(url)), options)

    private companion object {
        const val NOTICE_ICON = 96
    }

    private fun start(intent: Intent, options: Bundle?): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        Log.w("Guppy", "app not opened: ${e.javaClass.simpleName}")
        false
    }
}
