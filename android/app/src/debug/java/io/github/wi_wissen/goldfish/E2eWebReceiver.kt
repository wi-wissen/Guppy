package io.github.wi_wissen.goldfish

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.util.Base64
import android.view.accessibility.AccessibilityNodeInfo
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.WebfilterSettings
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** For android/e2e/webapps.py: the switches of the classroom without a teacher, closing the windows, and reading the screen. Not part of any release. */
class E2eWebReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val graph = context.graph
        if (intent.hasExtra("close")) {
            graph.windows.close()
            return pending.finish()
        }
        if (intent.hasExtra("read")) {
            pending.setResult(1, Base64.encodeToString(read().toString().toByteArray(), Base64.NO_WRAP), null)
            return pending.finish()
        }
        graph.scope.launch {
            val block = Block.entries.first { it.id == intent.getStringExtra("block") }
            val settings = intent.getStringExtra("sites")?.let { sites ->
                WebfilterSettings(WebfilterSettings.Mode.BLOCK, emptySet(), sites.split(','), emptyList())
            }
            pending.setResult(1, graph.blocks.set(block, intent.getBooleanExtra("on", false), settings).toString(), null)
            pending.finish()
        }
    }

    /**
     * What an accessibility service finds on the screen. "uiautomator dump" ends the other services for every look, and
     * WebView then has no texts ready.
     */
    private fun read(): JSONArray {
        val found = JSONArray()
        fun add(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 60 || found.length() > 1500 || !node.isVisibleToUser) return
            val place = Rect().also(node::getBoundsInScreen)
            found.put(
                JSONObject().put("text", node.text?.toString().orEmpty()).put("content-desc", node.contentDescription?.toString().orEmpty())
                    .put("clickable", node.isClickable.toString()).put("checked", "false")
                    .put("bounds", "[${place.left},${place.top}][${place.right},${place.bottom}]"),
            )
            for (at in 0 until node.childCount) add(node.getChild(at), depth + 1)
        }
        add(GuppyAccessibilityService.instance.value?.rootInActiveWindow, 0)
        return found
    }
}
