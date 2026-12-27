package io.github.wi_wissen.goldfish.capture

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import io.github.wi_wissen.goldfish.classroom.RemoteInput
import io.github.wi_wissen.goldfish.classroom.SpecialKey
import java.util.ArrayDeque
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Carries out what a teacher does who controls the tablet, through the accessibility service. */
class InputInjector(private val service: AccessibilityService) {
    private val main = Handler(Looper.getMainLooper())

    /**
     * Everything in the order in which the teacher did it. Android runs one gesture at a time and cancels the running one
     * when the next arrives, and an app shows a letter a moment after it got it: the next one builds on what the field
     * says. So each waits for the one before.
     */
    private val actions = ArrayDeque<() -> Unit>()
    private var settling = false

    /** The touch that is being carried out, or 0. */
    private var touching = 0
    private var touches = 0
    private var waitingTouches = 0
    private var touchedAt = -FIELD_MAX_MS

    private val target = TapTarget(service)
    private val search = Executors.newSingleThreadExecutor { Thread(it, "tap-target").apply { isDaemon = true } }

    /** What lies where the button went down: known by the time it is let go. */
    private class Pressed(val x: Int, val y: Int, val display: Int, val entry: CompletableFuture<AccessibilityNodeInfo?>)
    private var pressed: Pressed? = null

    /** Where the teacher's view comes from, so that is where clicks go. */
    @Volatile
    var display: Int = Display.DEFAULT_DISPLAY

    fun input(event: RemoteInput) {
        main.post {
            when (event) {
                is RemoteInput.Press -> pressed = look(event.x, event.y)
                is RemoteInput.Tap -> tap(event.x, event.y, TAP_MS, AccessibilityAction.ACTION_CLICK)
                is RemoteInput.LongPress -> tap(event.x, event.y, LONG_PRESS_MS, AccessibilityAction.ACTION_LONG_CLICK)
                is RemoteInput.Swipe -> gesture(event.points.map { it.x to it.y }, event.points.last().atMs)
                is RemoteInput.Scroll -> scroll(event)
                is RemoteInput.Text -> inOrder { onceThereIsAField { text(event.text) } }
                is RemoteInput.Key -> inOrder { if (event.key in EVERYWHERE) key(event) else onceThereIsAField { key(event) } }
            }
        }
    }

    private fun inOrder(action: () -> Unit) {
        if (actions.size >= MAX_ACTIONS) return
        actions += action
        nextAction()
    }

    private fun nextAction() {
        while (!settling && touching == 0) (actions.poll() ?: return)()
    }

    /** A tap brings a text field to life only after a moment. What was typed right behind it would be lost, or go to the field before. */
    private fun onceThereIsAField(action: () -> Unit) {
        val since = SystemClock.uptimeMillis() - touchedAt
        if (since < FIELD_MIN_MS || since < FIELD_MAX_MS && !hasField()) {
            settling = true
            main.postDelayed({
                settling = false
                onceThereIsAField(action)
                nextAction()
            }, FIELD_LOOK_MS)
        } else {
            action()
        }
    }

    private fun hasField() =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && service.inputMethod?.currentInputConnection != null || focused() != null

    private fun settle(node: AccessibilityNodeInfo, length: Int) {
        settling = true
        val end = SystemClock.uptimeMillis() + SETTLE_MS
        val look = object : Runnable {
            override fun run() {
                val shown = node.refresh() && node.content().length == length
                if (shown || SystemClock.uptimeMillis() >= end) {
                    // The app may still have to draw what Enter then sends.
                    main.postDelayed({ settling = false; nextAction() }, FRAME_MS)
                } else {
                    main.postDelayed(this, FRAME_MS)
                }
            }
        }
        main.post(look)
    }

    private fun gesture(points: List<Pair<Int, Int>>, durationMs: Long) {
        val gesture = build(points, durationMs)
        touch(durationMs) { dispatch(gesture, it) }
    }

    private fun build(points: List<Pair<Int, Int>>, durationMs: Long): GestureDescription {
        val path = Path()
        points.forEachIndexed { index, (x, y) ->
            val px = x.coerceAtLeast(0).toFloat()
            val py = y.coerceAtLeast(0).toFloat()
            if (index == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        val duration = durationMs.coerceIn(MIN_MS, GestureDescription.getMaxGestureDuration())
        return GestureDescription.Builder().setDisplayId(display).addStroke(GestureDescription.StrokeDescription(path, 0, duration)).build()
    }

    /** [start] gets the number of the touch, and [finished] is called with it. */
    private fun touch(durationMs: Long, start: (Int) -> Unit) {
        if (waitingTouches >= MAX_WAITING || actions.size >= MAX_ACTIONS) return
        waitingTouches++
        inOrder {
            waitingTouches--
            val number = ++touches
            touching = number
            // Android did not answer, for example because the screen went off: the others must not wait forever.
            main.postDelayed({ finished(number) }, durationMs.coerceAtMost(GestureDescription.getMaxGestureDuration()) + LOST_MS)
            start(number)
        }
    }

    private fun dispatch(gesture: GestureDescription, number: Int) {
        val done = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(description: GestureDescription?) = finished(number)
            override fun onCancelled(description: GestureDescription?) = finished(number)
        }
        if (!service.dispatchGesture(gesture, done, main)) finished(number)
    }

    private fun finished(number: Int) {
        if (touching != number) return
        touching = 0
        touchedAt = SystemClock.uptimeMillis()
        nextAction()
    }

    private fun look(x: Int, y: Int): Pressed {
        val display = display
        val entry = CompletableFuture.supplyAsync({
            try { target.find(display, x, y) } catch (_: RuntimeException) { null }
        }, search)
        return Pressed(x, y, display, entry)
    }

    /** Clicks an entry of a list; everything else gets the gesture. Exactly one of the two happens. */
    private fun tap(x: Int, y: Int, durationMs: Long, action: AccessibilityAction) {
        val known = pressed?.takeIf { it.x == x && it.y == y && it.display == display }
        pressed = null
        val there = known ?: look(x, y) // the right button is a long press at once
        val gesture = build(listOf(x to y), durationMs)
        touch(durationMs) { number ->
            val decided = AtomicBoolean()
            val begin = SystemClock.uptimeMillis()
            val instead = Runnable {
                if (decided.compareAndSet(false, true)) {
                    say("gesture", action, begin)
                    dispatch(gesture, number)
                }
            }
            main.postDelayed(instead, if (known != null) SEARCH_AFTER_PRESS_MS else SEARCH_MS)
            there.entry.thenAcceptAsync({ entry ->
                if (entry == null || action !in entry.actionList) {
                    main.removeCallbacks(instead)
                    main.postAtFrontOfQueue(instead)
                } else if (decided.compareAndSet(false, true)) {
                    main.removeCallbacks(instead)
                    // No gesture after a refusal: an app that is slow says no as well, and may still do it.
                    entry.performAction(action.id)
                    say("click", action, begin)
                    main.post { finished(number) }
                }
            }, search)
        }
    }

    private fun say(what: String, action: AccessibilityAction, begin: Long) {
        if (!Log.isLoggable(TAG, Log.DEBUG)) return
        Log.d(TAG, "$what ${if (action == AccessibilityAction.ACTION_CLICK) "short" else "long"} after ${SystemClock.uptimeMillis() - begin} ms")
    }

    /** A step of the wheel moves the content by a fixed piece, as a short swipe the other way. */
    private fun scroll(event: RemoteInput.Scroll) {
        val screen = service.getSystemService(DisplayManager::class.java).getDisplay(display) ?: return
        val metrics = service.createDisplayContext(screen).resources.displayMetrics
        val step = (SCROLL_DP * metrics.density).toInt()
        val toX = (event.x - event.dx * step).coerceIn(1, metrics.widthPixels - 1)
        val toY = (event.y - event.dy * step).coerceIn(1, metrics.heightPixels - 1)
        gesture(listOf(event.x to event.y, toX to toY), SCROLL_MS)
    }

    private fun text(text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val connection = service.inputMethod?.currentInputConnection
            if (connection != null) {
                connection.commitText(text, 1, null)
                return
            }
        }
        editFocused { content, start, end -> content.replaceRange(start, end, text) to start + text.length }
    }

    private fun key(event: RemoteInput.Key) {
        when (event.key) {
            SpecialKey.BACK -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            SpecialKey.HOME -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            SpecialKey.RECENTS -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            SpecialKey.COPY -> focused()?.performAction(AccessibilityNodeInfo.ACTION_COPY)
            SpecialKey.CUT -> focused()?.performAction(AccessibilityNodeInfo.ACTION_CUT)
            SpecialKey.PASTE -> focused()?.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            SpecialKey.SELECT_ALL -> focused()?.let { it.select(0, it.content().length) }
            else -> if (!pressKey(event)) withoutKeys(event)
        }
    }

    /** From Android 13 on an accessibility service can send keys to the text field in use. */
    private fun pressKey(event: RemoteInput.Key): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val connection = service.inputMethod?.currentInputConnection ?: return false
        val code = KEY_CODES[event.key] ?: return false
        var meta = 0
        if (event.ctrl || event.key == SpecialKey.UNDO) meta = meta or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if (event.shift) meta = meta or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        val now = SystemClock.uptimeMillis()
        connection.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
        connection.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta))
        return true
    }

    /** Android 11 and 12, and everywhere no text field is in use. */
    private fun withoutKeys(event: RemoteInput.Key) {
        when (event.key) {
            SpecialKey.ENTER -> focused()?.let {
                typed = null
                if (it.isMultiLine) insert("\n") else it.performAction(AccessibilityAction.ACTION_IME_ENTER.id)
            }
            SpecialKey.BACKSPACE -> editFocused { content, start, end ->
                val from = if (start == end) before(content, start) else start
                content.removeRange(from, end) to from
            }
            SpecialKey.DELETE -> editFocused { content, start, end ->
                content.removeRange(start, if (start == end) after(content, end) else end) to start
            }
            SpecialKey.LEFT -> focused()?.let { node -> before(node.content(), node.selection().first).let { node.select(it, it) } }
            SpecialKey.RIGHT -> focused()?.let { node -> after(node.content(), node.selection().second).let { node.select(it, it) } }
            SpecialKey.LINE_START -> focused()?.select(0, 0)
            SpecialKey.LINE_END -> focused()?.let { node -> node.content().length.let { node.select(it, it) } }
            SpecialKey.PAGE_UP, SpecialKey.UP -> page(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            SpecialKey.PAGE_DOWN, SpecialKey.DOWN -> page(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            else -> Unit
        }
    }

    private fun insert(text: String) = editFocused { content, start, end -> content.replaceRange(start, end, text) to start + text.length }

    private fun focused(): AccessibilityNodeInfo? =
        service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.refresh() && it.isEditable }
            // Apps made with Compose name the field in use only after somebody has looked at it.
            ?: find(service.rootInActiveWindow) { it.isFocused && it.isEditable }

    private fun find(node: AccessibilityNodeInfo?, matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (node == null || matches(node)) return node
        for (index in 0 until node.childCount) find(node.getChild(index), matches)?.let { return it }
        return null
    }

    /** What the teacher typed into a password field, which hands out dots instead of its text. */
    private var typed: Pair<AccessibilityNodeInfo, String>? = null

    /** The teacher has stopped controlling the tablet: what still waits would go to whatever is in front now. */
    fun forget() {
        main.post {
            typed = null
            pressed = null
            actions.clear()
            waitingTouches = 0
        }
    }

    /** The hint of an empty field is not its content. */
    private fun AccessibilityNodeInfo.content(): String = if (isShowingHintText) "" else text?.toString().orEmpty()

    private fun AccessibilityNodeInfo.selection(): Pair<Int, Int> {
        val length = content().length
        val start = if (textSelectionStart < 0) length else textSelectionStart.coerceAtMost(length)
        val end = if (textSelectionEnd < 0) length else textSelectionEnd.coerceAtMost(length)
        return minOf(start, end) to maxOf(start, end)
    }

    private fun AccessibilityNodeInfo.select(start: Int, end: Int): Boolean {
        val where = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end)
        }
        return performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, where)
    }

    /** [edit] gets the text and the selection and returns the new text and the place of the cursor. */
    private fun editFocused(edit: (String, Int, Int) -> Pair<String, Int>) {
        val node = focused() ?: return
        var content = node.content()
        if (node.isPassword && content.isNotEmpty()) {
            // Writing the dots back would destroy what is in there.
            content = typed?.takeIf { it.first == node && it.second.length == content.length }?.second ?: return
        }
        val (start, end) = node.selection()
        val (text, cursor) = edit(content, start, end)
        typed = if (node.isPassword) node to text else null
        val value = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, value)) {
            node.select(cursor, cursor)
            settle(node, text.length)
        }
    }

    private fun page(action: Int) {
        find(service.rootInActiveWindow) { it.isScrollable }?.performAction(action)
    }

    private fun before(text: String, at: Int) = if (at <= 0) 0 else text.offsetByCodePoints(at, -1)
    private fun after(text: String, at: Int) = if (at >= text.length) text.length else text.offsetByCodePoints(at, 1)

    private companion object {
        const val TAP_MS = 60L
        const val LONG_PRESS_MS = 700L
        const val SCROLL_MS = 120L
        const val SEARCH_MS = 150L
        const val SEARCH_AFTER_PRESS_MS = 50L
        const val LOST_MS = 2_000L
        const val FIELD_MIN_MS = 100L
        const val FIELD_MAX_MS = 800L
        const val FIELD_LOOK_MS = 40L
        val EVERYWHERE = setOf(SpecialKey.BACK, SpecialKey.HOME, SpecialKey.RECENTS)
        const val TAG = "GuppyTap" // "setprop log.tag.GuppyTap DEBUG" tells how long the search takes
        const val MIN_MS = 20L
        const val SCROLL_DP = 90
        const val MAX_WAITING = 20
        const val MAX_ACTIONS = 200
        const val SETTLE_MS = 300L
        const val FRAME_MS = 20L
        val KEY_CODES = mapOf(
            SpecialKey.ENTER to KeyEvent.KEYCODE_ENTER, SpecialKey.BACKSPACE to KeyEvent.KEYCODE_DEL,
            SpecialKey.DELETE to KeyEvent.KEYCODE_FORWARD_DEL, SpecialKey.TAB to KeyEvent.KEYCODE_TAB,
            SpecialKey.LEFT to KeyEvent.KEYCODE_DPAD_LEFT, SpecialKey.RIGHT to KeyEvent.KEYCODE_DPAD_RIGHT,
            SpecialKey.UP to KeyEvent.KEYCODE_DPAD_UP, SpecialKey.DOWN to KeyEvent.KEYCODE_DPAD_DOWN,
            SpecialKey.PAGE_UP to KeyEvent.KEYCODE_PAGE_UP, SpecialKey.PAGE_DOWN to KeyEvent.KEYCODE_PAGE_DOWN,
            SpecialKey.LINE_START to KeyEvent.KEYCODE_MOVE_HOME, SpecialKey.LINE_END to KeyEvent.KEYCODE_MOVE_END,
            SpecialKey.UNDO to KeyEvent.KEYCODE_Z,
        )
    }
}
