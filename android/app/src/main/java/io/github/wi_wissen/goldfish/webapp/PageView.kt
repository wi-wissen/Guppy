package io.github.wi_wissen.goldfish.webapp

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.WebView
import io.github.wi_wissen.goldfish.ui.learnNothing

/**
 * A web view that loads its page again when it is pulled down, but only where the page itself does not scroll: Android
 * reports the end of scrolling ([onOverScrolled]) only when no part of the page has taken the movement.
 */
@SuppressLint("ViewConstructor") // only made in code
class PageView(context: Context, private val onPull: (Float) -> Unit, private val onReload: () -> Unit) : WebView(context) {
    private val distance = DISTANCE_DP * resources.displayMetrics.density
    private var lastY = 0f

    /** Where the finger was when the page had reached its end. */
    private var from: Float? = null

    @SuppressLint("ClickableViewAccessibility") // no click; everything goes on to the page
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> stop()
            MotionEvent.ACTION_MOVE -> from?.let { start ->
                if (event.y <= start - distance / 8) stop() else onPull(((event.y - start) / distance).coerceIn(0f, 1f))
            }
            MotionEvent.ACTION_UP -> {
                val reload = from?.let { event.y - it >= distance } == true
                stop()
                if (reload) onReload()
            }
            MotionEvent.ACTION_CANCEL -> stop()
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) firstY = event.y
        lastY = event.y
        return super.onTouchEvent(event)
    }

    /** A name typed into a page is not to be offered to the next pupil. */
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? = super.onCreateInputConnection(outAttrs).also { outAttrs.learnNothing() }

    private var firstY = 0f

    override fun onOverScrolled(scrollX: Int, scrollY: Int, clampedX: Boolean, clampedY: Boolean) {
        super.onOverScrolled(scrollX, scrollY, clampedX, clampedY)
        if (clampedY && scrollY <= 0 && lastY > firstY && from == null) from = lastY
    }

    private fun stop() {
        if (from != null) onPull(0f)
        from = null
    }

    private companion object {
        const val DISTANCE_DP = 120
    }
}
