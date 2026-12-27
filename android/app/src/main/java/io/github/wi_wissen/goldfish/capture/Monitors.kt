package io.github.wi_wissen.goldfish.capture

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.MonitorCoverActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * On a connected monitor there is what Android brings, usually the picture of the tablet. The lock page and the cover hold
 * there too: ClassroomOverlay lays them over a monitor with a picture of its own.
 */
class Monitors(private val context: Context, private val graph: AppGraph) {
    private val displays = context.getSystemService(DisplayManager::class.java)
    private val connected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = connected.asStateFlow()

    fun start() {
        connected.value = displays.monitors().isNotEmpty()
        displays.registerDisplayListener(
            object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) = refresh()
                override fun onDisplayRemoved(displayId: Int) = refresh()
                override fun onDisplayChanged(displayId: Int) = Unit
            },
            Handler(Looper.getMainLooper()),
        )
    }

    private fun refresh() {
        val before = connected.value
        connected.value = displays.monitors().isNotEmpty()
        if (before && !connected.value) stayCovered()
    }

    /** Android moves the apps of an unplugged monitor to the tablet, where they would lie over the lock page. */
    private fun stayCovered() {
        graph.scope.launch {
            repeat(MOVES) {
                delay(MOVE_MS)
                if (graph.kiosk.screen.value.run { held || covered }) graph.focusHome()
            }
        }
    }

    /** Without the accessibility service, which otherwise does this. */
    fun cover() {
        val monitor = displays.monitors().firstOrNull()?.displayId ?: return
        try {
            context.startActivity(Intent(context, MonitorCoverActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), ActivityOptions.makeBasic().setLaunchDisplayId(monitor).toBundle())
        } catch (e: RuntimeException) {
            Log.w("Guppy", "monitor not usable: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val MOVES = 4
        const val MOVE_MS = 700L
    }
}

/** Connected monitors. The recording of this app is a display too, but nobody sits in front of it. */
fun DisplayManager.monitors(): List<Display> = getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
    .filter { it.displayId != Display.DEFAULT_DISPLAY && it.name != CaptureService.DISPLAY_NAME }
