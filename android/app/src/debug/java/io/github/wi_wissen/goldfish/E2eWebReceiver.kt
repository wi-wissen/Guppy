package io.github.wi_wissen.goldfish

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.util.Base64
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.WebfilterSettings
import kotlinx.coroutines.Dispatchers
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
        intent.getStringExtra("kiosk")?.let { address ->
            val taken = runCatching { graph.kiosk.startTemporary(listOf(address), 5) }.isSuccess
            pending.setResult(1, if (taken) "taken" else "refused", null)
            return pending.finish()
        }
        intent.getStringExtra("suspend")?.let { app ->
            val left = runCatching { graph.control.setSuspended(listOf(app), intent.getBooleanExtra("on", false)) }
            pending.setResult(1, if (left.getOrNull()?.isEmpty() == true) "done" else "refused $left", null)
            return pending.finish()
        }
        if (intent.hasExtra("read")) {
            graph.scope.launch(Dispatchers.IO) {
                val answer = try {
                    read().toString()
                } catch (e: Exception) {
                    JSONObject().put("error", "$e").toString()
                }
                pending.setResult(1, Base64.encodeToString(answer.toByteArray(), Base64.NO_WRAP), null)
                pending.finish()
            }
            return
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
    private fun read(): JSONObject {
        val found = JSONArray()
        fun add(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 60 || found.length() > 1500) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && !node.refresh()) return
            val place = Rect().also(node::getBoundsInScreen)
            if (!place.isEmpty && node.isVisibleToUser) found.put(
                JSONObject().put("text", node.text?.toString().orEmpty()).put("content-desc", node.contentDescription?.toString().orEmpty())
                    .put("clickable", node.isClickable.toString()).put("checked", "false")
                    .put("bounds", "[${place.left},${place.top}][${place.right},${place.bottom}]"),
            )
            for (at in 0 until node.childCount) add(node.getChild(at), depth + 1)
        }
        val service = GuppyAccessibilityService.instance.value ?: error("no service")
        // The service asks for no events, so Android does not tell it when what it has read before is out of date.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) service.clearCache()
        val seen = JSONArray()
        for (window in service.windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }) {
            val before = found.length()
            val root = window.root
            // The window in front covers the others.
            if (window.isActive || window.isFocused) add(root, 0)
            seen.put("${window.title} layer=${window.layer} active=${window.isActive} focused=${window.isFocused} root=${root?.packageName} nodes=${found.length() - before}")
        }
        return JSONObject().put("nodes", found).put("windows", seen)
    }
}
