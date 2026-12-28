package io.github.wi_wissen.goldfish.apps

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.BlockedNumberContract
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Settings
import android.provider.UserDictionary
import android.util.Log
import android.view.accessibility.AccessibilityManager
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
    /** An app is opened from here, by whatever way. */
    private val onOpen: (String) -> Unit = {},
    /** Whatever the school names, it is always shown. */
    private val named: () -> Set<String> = { emptySet() },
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
     * What "Alle Apps" offers is what a pupil can leave something in, so the reset empties
     * the same list, and every browser. Some things are not in the apps that show them, see [STORES].
     */
    fun emptiedPackages(): List<String> = (browsers() + offered() + stores()).distinct()

    private fun stores(): List<String> = STORES.mapNotNull { packages.resolveContentProvider(it, 0)?.packageName } +
        query(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"))

    fun browsers(): List<String> = query(
        Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org")).addCategory(Intent.CATEGORY_BROWSABLE),
    ).filter { it !in notOffered }

    /** What follows the web filter only if it is in AppSettings.FILTERED: the browsers, and our app for YouTube. */
    fun onTheWeb(): List<String> = browsers() + offered().filter { it == StandardApps.LIBRETUBE }

    fun isOffered(packageName: String): Boolean = packageName in offered()

    fun aids(): Set<String> = context.getSystemService(AccessibilityManager::class.java)
        ?.installedAccessibilityServiceList.orEmpty().map { it.resolveInfo.serviceInfo.packageName }.toSet() - notOffered - settingsPackage()

    /** What anybody finds in "Alle Apps". */
    fun offered(): List<String> =
        query(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)).filter { it !in hidden() }

    /** What learns the words somebody types. Android keeps which one is chosen, and its languages. Not what only listens. */
    fun keyboards(): List<String> = inputMethods()
        .filter { method -> method.subtypeCount == 0 || (0 until method.subtypeCount).any { method.getSubtypeAt(it).mode == "keyboard" } }
        .map { it.packageName }.distinct()

    /** With keys attached Android shows no keyboard, unless somebody wants both. */
    fun showsKeyboard(): Boolean {
        val now = context.resources.configuration
        val keys = now.keyboard == Configuration.KEYBOARD_QWERTY && now.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO
        return !keys || try {
            Settings.Secure.getInt(context.contentResolver, "show_ime_with_hard_keyboard", 0) == 1
        } catch (_: SecurityException) {
            false
        }
    }

    private fun inputMethods() = context.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList.orEmpty()

    /** The settings and the app store are not for pupils and must not be emptied. */
    fun settingsPackage(): String =
        packages.resolveActivity(Intent(Settings.ACTION_SETTINGS), 0)?.activityInfo?.packageName ?: "com.android.settings"

    /** Every app that can be a start screen, also only on a monitor. */
    fun homeScreens(): Set<String> = listOf(Intent.CATEGORY_HOME, Intent.CATEGORY_SECONDARY_HOME)
        .flatMap { query(Intent(Intent.ACTION_MAIN).addCategory(it)) }.toSet()

    /** The start screens of the manufacturer. Android's stand-in while it starts is part of the settings. */
    fun otherHomes(): List<ComponentName> =
        packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_ALL)
            .map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
            .filter { it.packageName != context.packageName && it.packageName != settingsPackage() }

    /**
     * What "Alle Apps" leaves out, and nothing else: docs/SPEC.md, "Startbildschirm der Schule". A keyboard that came with
     * the tablet only opens settings of its own.
     */
    private fun hidden(): Set<String> = notOffered + settingsPackage() +
        (inputMethods().map { it.packageName }.filter(::isPartOfAndroid) + homeScreens() - named())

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

    /** Also of this app, which stands for "Meine Dateien" in a kiosk. */
    fun icon(packageName: String): Drawable? =
        if (packageName == context.packageName) context.applicationInfo.loadIcon(packages) else load(packageName)?.icon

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

    /** [anew]: without anything that is still open in its window. */
    fun open(packageName: String, options: Bundle? = null, anew: Boolean = false): Boolean =
        packages.getLaunchIntentForPackage(packageName)?.let {
            if (anew) it.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK) else onOpen(packageName)
            start(it, options)
        } ?: false

    fun openPage(url: String, options: Bundle? = null): Boolean = start(Intent(Intent.ACTION_VIEW, Uri.parse(url)), options)

    private companion object {
        const val NOTICE_ICON = 96

        /**
         * What several apps share, by the name of the content provider. Not the store of pictures and files: the reset
         * takes its entries out one by one (MediaList). Not the one for text messages: it also holds the way into the mobile network.
         */
        val STORES = listOf(
            ContactsContract.AUTHORITY, CallLog.AUTHORITY, CalendarContract.AUTHORITY, UserDictionary.AUTHORITY,
            BlockedNumberContract.AUTHORITY, "downloads",
        )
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
