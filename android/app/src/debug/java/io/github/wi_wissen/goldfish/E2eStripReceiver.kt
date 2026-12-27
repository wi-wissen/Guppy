package io.github.wi_wissen.goldfish

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.TextView
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService

/** Trial only: a strip over Android's status bar above every app, and a sheet that comes from it. */
class E2eStripReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val service = GuppyAccessibilityService.instance.value ?: return setResult(1, "no service", null)
        val problem = runCatching {
            when (intent.getStringExtra("do")) {
                "on" -> on(service)
                "off" -> { sheet?.let(::remove); strip?.let(::remove); sheet = null; strip = null }
            }
        }.exceptionOrNull()
        val bar = service.windows.any { it.type == AccessibilityWindowInfo.TYPE_SYSTEM && it.root?.findAccessibilityNodeInfosByViewId("com.android.systemui:id/clock")?.isNotEmpty() == true }
        setResult(1, "problem=$problem strip=${strip?.isShown} sheet=${sheet?.tag} insets_visible=$visible bar_window=$bar height=${strip?.height} touches=$touches in_front=${service.rootInActiveWindow?.packageName}", null)
    }

    private fun remove(view: View) { runCatching { view.context.getSystemService(WindowManager::class.java).removeView(view) } }

    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    private fun on(service: AccessibilityService) {
        strip?.let(::remove)
        val manager = service.getSystemService(WindowManager::class.java)
        val density = service.resources.displayMetrics.density
        val height = manager.maximumWindowMetrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top.coerceAtLeast((24 * density).toInt())
        val view = View(service)
        view.setOnApplyWindowInsetsListener { _, insets -> insets.also { visible = it.isVisible(WindowInsets.Type.statusBars()) } }
        var from = 0f
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { touches++; from = event.rawY }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL -> if (event.rawY - from > 8 * density && sheet == null) open(service, if (event.rawX < view.width / 2) "left" else "right")
            }
            true
        }
        manager.addView(
            view,
            LayoutParams(
                LayoutParams.MATCH_PARENT, height, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP; title = "Guppy strip"; fitInsetsTypes = 0 },
        )
        strip = view
    }

    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    private fun open(service: AccessibilityService, side: String) {
        val manager = service.getSystemService(WindowManager::class.java)
        val density = service.resources.displayMetrics.density
        val view = object : TextView(service) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) close()
                return true
            }
        }
        view.text = "GUPPY SHEET $side"
        view.setTextColor(Color.WHITE)
        view.setBackgroundColor(0xff1b2b4b.toInt())
        view.setPadding(60, 60, 60, 60)
        view.isFocusableInTouchMode = true
        view.tag = side
        view.setOnTouchListener { _, event -> (event.actionMasked == MotionEvent.ACTION_OUTSIDE).also { if (it) close() } }
        manager.addView(
            view,
            LayoutParams(
                (360 * density).toInt(), (300 * density).toInt(), LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or LayoutParams.FLAG_ALT_FOCUSABLE_IM, PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or if (side == "left") Gravity.LEFT else Gravity.RIGHT; title = "Guppy sheet" },
        )
        sheet = view
        if (android.os.Build.VERSION.SDK_INT >= 33) view.findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(0) { close() }
        view.requestFocus()
    }

    private fun close() {
        sheet?.let(::remove)
        sheet = null
    }

    private companion object {
        var strip: View? = null
        var sheet: View? = null
        var visible: Boolean? = null
        var touches = 0
    }
}
