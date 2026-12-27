package io.github.wi_wissen.goldfish.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.graphics.Region
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.RequiresApi

/**
 * Some lists look closely at a tap and take only that of a real finger, above all Android's file dialog. Their entries
 * can be clicked without one. Everything else gets the gesture, because a click knows no place: in a text field the
 * cursor belongs where the teacher tapped, and a map, a drawing or a game would not know what was meant.
 */
class TapTarget(private val service: AccessibilityService) {
    /** The entry of a list at this place, or null: also if a button lies in the entry. Asks the app in front, so it may take a while. */
    fun find(display: Int, x: Int, y: Int): AccessibilityNodeInfo? {
        val window = topmost(display, x, y) ?: return null
        var found: AccessibilityNodeInfo? = null
        var parent: AccessibilityNodeInfo? = null
        // The whole page at once: every question to the app costs time, and the teacher waits for it.
        var node = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) window.getRoot(PAGE) else window.root
        var asked = 0
        val bounds = Rect()
        while (node != null) {
            if (node.className == WEB_VIEW) return null
            if (node.isVisibleToUser && (node.isClickable || node.isLongClickable || node.takesClicks())) found = node.takeIf { it.isEntry(parent) }
            var next: AccessibilityNodeInfo? = null
            for (index in node.childCount - 1 downTo 0) { // the last one lies above the others
                if (++asked > MAX_ASKED) return null
                val child = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) node.getChild(index, PAGE) else node.getChild(index)) ?: continue
                child.getBoundsInScreen(bounds)
                if (child.isVisibleToUser && bounds.contains(x, y)) {
                    next = child
                    break
                }
            }
            parent = node
            node = next
        }
        return found
    }

    /** Whether [entry] can still be seen and touched at this place. */
    fun isStillThere(entry: AccessibilityNodeInfo, display: Int, x: Int, y: Int): Boolean {
        if (topmost(display, x, y)?.id != entry.windowId || !entry.refresh() || !entry.isVisibleToUser) return false
        return Rect().also(entry::getBoundsInScreen).contains(x, y)
    }

    /** The page of an app that lies on top at this place. Null if it is something else: our own note or lock page may lie above. */
    private fun topmost(display: Int, x: Int, y: Int): AccessibilityWindowInfo? {
        val region = Region()
        return service.windowsOnAllDisplays.get(display).orEmpty().sortedByDescending { it.layer }.firstOrNull {
            it.getRegionInScreen(region)
            region.contains(x, y)
        }?.takeIf { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
    }

    /** The file dialog says it only here. */
    private fun AccessibilityNodeInfo.takesClicks() =
        AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK in actionList || AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK in actionList

    private fun AccessibilityNodeInfo.isEntry(parent: AccessibilityNodeInfo?) =
        !isEditable && (collectionItemInfo != null || parent?.collectionInfo != null)

    private companion object {
        const val WEB_VIEW = "android.webkit.WebView"
        const val MAX_ASKED = 300

        @get:RequiresApi(Build.VERSION_CODES.TIRAMISU)
        val PAGE: Int
            get() = AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_DEPTH_FIRST or AccessibilityNodeInfo.FLAG_PREFETCH_UNINTERRUPTIBLE
    }
}
