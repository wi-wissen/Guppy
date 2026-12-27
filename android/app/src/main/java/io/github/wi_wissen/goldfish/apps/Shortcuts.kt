package io.github.wi_wissen.goldfish.apps

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.Process
import android.util.Log
import androidx.core.graphics.drawable.toBitmap

/** What an app offers on a long press on its icon. */
class Shortcut(val packageName: String, val id: String, val label: String, val icon: Bitmap?)

/** The apps' own shortcuts. Android gives them to the home app only. */
class Shortcuts(private val context: Context) {
    private val launcher = context.getSystemService(LauncherApps::class.java)
    private val icons = HashMap<String, Bitmap?>()

    /** By app. Empty as long as Guppy is not the home app. */
    @Synchronized
    fun all(): Map<String, List<Shortcut>> = try {
        if (!launcher.hasShortcutHostPermission()) return emptyMap()
        val query = LauncherApps.ShortcutQuery()
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)
        launcher.getShortcuts(query, Process.myUserHandle()).orEmpty().filter { it.isEnabled }.groupBy { it.`package` }
            .mapValues { (_, those) -> chosen(those).map { Shortcut(it.`package`, it.id, (it.shortLabel ?: it.longLabel ?: "").toString(), icon(it)) }.filter { it.label.isNotBlank() } }
    } catch (e: RuntimeException) { // locked, or Android has just taken the right away
        Log.w("Guppy", "no shortcuts: ${e.javaClass.simpleName}")
        emptyMap()
    }

    private fun icon(shortcut: ShortcutInfo): Bitmap? = icons.getOrPut("${shortcut.`package`} ${shortcut.id} ${shortcut.lastChangedTimestamp}") {
        if (icons.size > MOST_ICONS) icons.clear()
        val density = context.resources.displayMetrics.densityDpi
        val size = (ICON_DP * context.resources.displayMetrics.density).toInt()
        runCatching { launcher.getShortcutIconDrawable(shortcut, density)?.toBitmap(size, size) }.getOrNull()
    }

    fun open(packageName: String, id: String, from: Rect?, options: Bundle?): Boolean = try {
        launcher.startShortcut(packageName, id, from, options, Process.myUserHandle())
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (e: RuntimeException) {
        Log.w("Guppy", "shortcut not opened: ${e.javaClass.simpleName}")
        false
    }

    companion object {
        private const val MOST = 4
        private const val DYNAMIC = 2
        private const val MOST_ICONS = 200
        private const val ICON_DP = 36

        /** Four at most, the app's fixed ones first, but at least two of those it changes: the choice of Launcher3 (PopupPopulator). */
        fun chosen(all: List<ShortcutInfo>): List<ShortcutInfo> = chosen(all, { it.isDeclaredInManifest }, { it.rank })

        internal fun <T> chosen(all: List<T>, isFixed: (T) -> Boolean, rank: (T) -> Int): List<T> {
            val (fixed, changing) = all.sortedBy(rank).partition(isFixed)
            val some = changing.take(maxOf(DYNAMIC, MOST - fixed.size))
            return fixed.take(MOST - some.size) + some
        }
    }
}
