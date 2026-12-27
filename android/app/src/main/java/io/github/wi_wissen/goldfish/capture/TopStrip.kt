package io.github.wi_wissen.goldfish.capture

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams

/**
 * Lies over Android's status bar while Guppy's start screen is in front and Android's quick settings are closed. Without
 * it a touch or a swipe from the top edge would reach the closed status bar and nobody else. Never above another app.
 */
class TopStrip(private val service: AccessibilityService) {
    private var view: View? = null

    @SuppressLint("ClickableViewAccessibility") // TalkBack reads the clock below; the same controls are in "Einstellungen"
    fun show(height: Int, touched: () -> Unit) {
        hide()
        Log.i("Guppy", "strip of $height")
        if (height <= 0) return
        val far = 8 * service.resources.displayMetrics.density
        var start = 0f
        var waiting = false
        val strip = View(service)
        strip.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        strip.setOnTouchListener { _, event ->
            Log.i("Guppy", "strip ${MotionEvent.actionToString(event.actionMasked)} ${event.rawY} $start $waiting")
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    start = event.rawY
                    waiting = true
                }
                MotionEvent.ACTION_MOVE -> if (waiting && event.rawY - start > far) {
                    waiting = false
                    touched()
                }
                MotionEvent.ACTION_UP -> if (waiting) {
                    waiting = false
                    touched()
                }
                // Android 16 takes a swipe from the edge over after a few steps. It was one all the same.
                MotionEvent.ACTION_CANCEL -> if (waiting) {
                    waiting = false
                    if (event.rawY > start) touched()
                }
            }
            true
        }
        val place = LayoutParams(
            LayoutParams.MATCH_PARENT, height, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP
            title = "Guppy top"
        }
        try {
            service.getSystemService(WindowManager::class.java).addView(strip, place)
            view = strip
        } catch (e: RuntimeException) {
            Log.w("Guppy", "no strip at the top: ${e.javaClass.simpleName}")
        }
    }

    fun hide() {
        view?.let { runCatching { service.getSystemService(WindowManager::class.java).removeView(it) } }
        view = null
    }
}
