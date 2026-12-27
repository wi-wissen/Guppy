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
import android.widget.LinearLayout
import io.github.wi_wissen.goldfish.R

/** The two halves of the upper edge, as on Android's tablets. */
enum class Side { NOTICES, CONTROLS }

/**
 * Lies over Android's status bar while that is visible but closed for this tablet. Without it a touch or a swipe from the
 * top edge would reach the closed bar and nobody else. Each half is a button, for whoever cannot swipe.
 */
class TopStrip(private val service: AccessibilityService) {
    private var view: View? = null
    private var shownHeight = 0

    /** [touched] gets the half and, for a tap, the place on the screen. */
    fun show(height: Int, touched: (Side, Float?) -> Unit) {
        if (view != null && height == shownHeight) return
        hide()
        if (height <= 0) return
        val halves = LinearLayout(service)
        for ((side, name) in listOf(Side.NOTICES to R.string.panel_notices, Side.CONTROLS to R.string.quick_title)) {
            halves.addView(half(side, name, touched), LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
        val place = LayoutParams(
            LayoutParams.MATCH_PARENT, height, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP
            fitInsetsTypes = 0
            title = "Guppy top"
        }
        try {
            service.getSystemService(WindowManager::class.java).addView(halves, place)
            view = halves
            shownHeight = height
        } catch (e: RuntimeException) {
            Log.w("Guppy", "no strip at the top: ${e.javaClass.simpleName}")
        }
    }

    @SuppressLint("ClickableViewAccessibility") // TalkBack clicks, see setOnClickListener
    private fun half(side: Side, name: Int, touched: (Side, Float?) -> Unit): View {
        val far = 8 * service.resources.displayMetrics.density
        var start = 0f
        var waiting = false
        return View(service).apply {
            contentDescription = service.getString(name)
            setOnClickListener { touched(side, null) }
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        start = event.rawY
                        waiting = true
                    }
                    MotionEvent.ACTION_MOVE -> if (waiting && event.rawY - start > far) {
                        waiting = false
                        touched(side, null)
                    }
                    MotionEvent.ACTION_UP -> if (waiting) {
                        waiting = false
                        touched(side, event.rawX)
                    }
                    // Android 16 takes a swipe from the edge over after a few steps. It was one all the same.
                    MotionEvent.ACTION_CANCEL -> if (waiting) {
                        waiting = false
                        if (event.rawY > start) touched(side, null)
                    }
                }
                true
            }
        }
    }

    fun hide() {
        view?.let { runCatching { service.getSystemService(WindowManager::class.java).removeView(it) } }
        view = null
    }
}
