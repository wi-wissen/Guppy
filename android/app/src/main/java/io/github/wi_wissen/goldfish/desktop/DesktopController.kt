package io.github.wi_wissen.goldfish.desktop

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.DesktopActivity
import io.github.wi_wissen.goldfish.capture.CaptureService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DesktopState(
    /** `desktop_mode` in android.json. */
    val allowed: Boolean = false,
    val keyboard: Boolean = false,
    /** A monitor that shows its own picture. */
    val monitor: Int? = null,
    /** The choice on the start screen; null: decided by keyboard and monitor. */
    val chosen: Boolean? = null,
) {
    /** The tablet's own screen shows taskbar and start menu. */
    val active: Boolean get() = allowed && (chosen ?: (keyboard || monitor != null))
}

/**
 * Works out when the tablet is a small PC. Android has no call to start its window mode or to ask for it, so the
 * app uses what is documented: it opens apps with a size and on a display. A tablet that has no free
 * windows ignores the size and shows the app in full.
 */
class DesktopController(private val context: Context, private val graph: AppGraph) {
    private val displays = context.getSystemService(DisplayManager::class.java)
    private val current = MutableStateFlow(DesktopState())
    val state: StateFlow<DesktopState> = current.asStateFlow()
    private var opened = 0

    private val hasWindows get() = context.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)

    fun start() {
        displays.registerDisplayListener(
            object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) = refresh()
                override fun onDisplayRemoved(displayId: Int) = refresh()
                override fun onDisplayChanged(displayId: Int) = Unit
            },
            Handler(Looper.getMainLooper()),
        )
        refresh()
    }

    /** Also called when a keyboard is connected, which Android reports as a new configuration. */
    @Synchronized
    fun refresh() {
        val before = current.value
        val configuration = context.resources.configuration
        val next = before.copy(
            allowed = graph.config.settings()?.android?.desktopMode == true,
            keyboard = hasKeyboard(configuration),
            monitor = displays.monitors().firstOrNull()?.displayId,
        )
        // Connecting or removing something decides anew.
        val changed = next.keyboard != before.keyboard || next.monitor != before.monitor
        current.value = if (changed) next.copy(chosen = null) else next
        if (next.allowed && next.monitor != null && next.monitor != before.monitor) showOnMonitor()
        if (next.monitor == null && before.monitor != null) stayCovered()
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

    @Synchronized
    fun choose(active: Boolean?) {
        current.value = current.value.copy(chosen = active)
    }

    /** Taskbar and start menu on the monitor. With [cover] it is the lock page, which also goes above an open app. */
    fun showOnMonitor(cover: Boolean = false) {
        val monitor = current.value.takeIf { it.allowed }?.monitor ?: return
        val intent = Intent(context, DesktopActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(DesktopActivity.COVER, cover)
        try {
            context.startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(monitor).toBundle())
        } catch (e: RuntimeException) {
            Log.w("Guppy", "monitor not usable: ${e.javaClass.simpleName}")
        }
    }

    /** How to open an app from the taskbar of [display]. */
    fun options(display: Display): Bundle {
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(display.displayId)
        if (hasWindows) {
            val size = Rect()
            context.createDisplayContext(display).resources.displayMetrics.let { size.set(0, 0, it.widthPixels, it.heightPixels) }
            options.launchBounds = windowBounds(size.width(), size.height(), opened++)
        }
        return options.toBundle()
    }

    companion object {
        fun hasKeyboard(configuration: Configuration): Boolean =
            configuration.keyboard == Configuration.KEYBOARD_QWERTY &&
                configuration.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO

        /** Every new window a little further down and to the right, never over the taskbar. */
        fun windowBounds(width: Int, height: Int, number: Int): Rect {
            val room = height - height / 12
            val w = width * 2 / 3
            val h = room * 4 / 5
            val step = number % STEPS
            val left = (width - w) * (step + 1) / (STEPS + 1)
            val top = (room - h) * (step + 1) / (STEPS + 1)
            return Rect(left, top, left + w, top + h)
        }

        private const val STEPS = 5
        private const val MOVES = 4
        private const val MOVE_MS = 700L
    }
}

/** Connected monitors. The recording of this app is a display too, but nobody sits in front of it. */
fun DisplayManager.monitors(): List<Display> = getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
    .filter { it.displayId != Display.DEFAULT_DISPLAY && it.name != CaptureService.DISPLAY_NAME }
