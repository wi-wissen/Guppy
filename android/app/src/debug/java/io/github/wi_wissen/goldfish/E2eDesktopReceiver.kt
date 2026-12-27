package io.github.wi_wissen.goldfish

import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import io.github.wi_wissen.goldfish.config.ConfigFile
import org.json.JSONObject

/** For android/e2e/desktop.py: what the taskbar on a monitor and a changed android.json do. */
class E2eDesktopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = context.graph
        val answer = when (intent.getStringExtra("do")) {
            // As a tap on an app in the start menu of the monitor.
            "open" -> {
                val monitor = graph.desktop.state.value.monitor ?: return setResult(1, "no monitor", null)
                val display = context.getSystemService(DisplayManager::class.java).getDisplay(monitor)
                graph.catalog.open(intent.getStringExtra("package")!!, graph.desktop.options(display)).toString()
            }
            // As on a slow tablet, where the page of the monitor comes only when an app is open there.
            "late" -> {
                val monitor = graph.desktop.state.value.monitor ?: return setResult(1, "no monitor", null)
                context.startActivity(
                    Intent(context, DesktopActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                    ActivityOptions.makeBasic().setLaunchDisplayId(monitor).toBundle(),
                )
                "ok"
            }
            "android_json" -> {
                graph.config.take(mapOf(ConfigFile.ANDROID to intent.getStringExtra("content")!!.toByteArray()), null, null)
                graph.desktop.refresh() // applySettings would also lock USB debugging and cut the connection of the test
                "ok"
            }
            else -> {
                val state = graph.desktop.state.value
                JSONObject().put("allowed", state.allowed).put("active", state.active).put("monitor", state.monitor ?: -1).toString()
            }
        }
        setResult(1, answer, null)
    }
}
