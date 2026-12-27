package io.github.wi_wissen.goldfish

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.ImageView
import android.widget.LinearLayout
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.ui.icon

/** Trial only: signs of Guppy beside Android's clock, above every app. */
class E2eMarksReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val service = GuppyAccessibilityService.instance.value ?: return setResult(1, "no service", null)
        val since = SystemClock.elapsedRealtime()
        val answer = runCatching {
            when (intent.getStringExtra("do")) {
                "show" -> show(service, intent.getBooleanExtra("pill", true))
                "hide" -> hide(service)
            }
            measure(service)
        }.getOrElse { it.toString() }
        setResult(1, "$answer | ${SystemClock.elapsedRealtime() - since} ms", null)
    }

    private fun bar(service: AccessibilityService) = service.windows.filter { it.type == AccessibilityWindowInfo.TYPE_SYSTEM }
        .mapNotNull { window -> window.root?.takeIf { it.packageName == "com.android.systemui" } }
        .firstOrNull { it.findAccessibilityNodeInfosByViewId("com.android.systemui:id/clock").isNotEmpty() }

    private fun AccessibilityNodeInfo.place(id: String): Rect? =
        findAccessibilityNodeInfosByViewId("com.android.systemui:id/$id").firstOrNull { it.isVisibleToUser }?.let { node -> Rect().also(node::getBoundsInScreen) }

    private fun measure(service: AccessibilityService): String {
        val kinds = service.windows.joinToString(";") { window ->
            val place = Rect().also(window::getBoundsInScreen)
            "${window.type}:${window.root?.packageName?.toString()?.substringAfterLast('.')}:${place.toShortString()}"
        }
        val bar = bar(service)
        val insets = service.getSystemService(WindowManager::class.java).maximumWindowMetrics.windowInsets
        return "clock ${bar?.place("clock")?.toShortString()} date ${bar?.place("date")?.toShortString()} right ${(bar?.place("system_icons") ?: bar?.place("battery"))?.toShortString()} " +
            "cutout ${insets.displayCutout?.boundingRects?.joinToString { it.toShortString() }} windows $kinds"
    }

    private fun show(service: AccessibilityService, pill: Boolean) {
        hide(service)
        val clock = bar(service)?.place("clock") ?: error("no clock, so no signs")
        val dp = service.resources.displayMetrics.density
        val view = LinearLayout(service).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding((6 * dp).toInt(), 0, (6 * dp).toInt(), 0)
            if (pill) background = GradientDrawable().apply { setColor(0xff1b2b4b.toInt()); cornerRadius = 10 * dp }
            for (block in listOf(Block.INTERNET, Block.WEBFILTER)) {
                addView(ImageView(service).apply { setImageResource(block.icon()); setColorFilter(if (pill) Color.WHITE else Color.GRAY) }, LinearLayout.LayoutParams((15 * dp).toInt(), (15 * dp).toInt()).apply { marginEnd = (4 * dp).toInt() })
            }
        }
        val place = LayoutParams(
            LayoutParams.WRAP_CONTENT, (20 * dp).toInt(), LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            fitInsetsTypes = 0
            x = clock.right + (8 * dp).toInt()
            y = clock.centerY() - (10 * dp).toInt()
            title = "Guppy marks"
        }
        service.getSystemService(WindowManager::class.java).addView(view, place)
        shown = view
    }

    private fun hide(service: AccessibilityService) {
        shown?.let { service.getSystemService(WindowManager::class.java).removeView(it) }
        shown = null
    }

    private companion object {
        var shown: View? = null
    }
}
