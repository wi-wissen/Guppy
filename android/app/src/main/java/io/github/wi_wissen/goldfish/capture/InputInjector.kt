package io.github.wi_wissen.goldfish.capture

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.InputMethod
import android.graphics.Path
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.view.Display
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import androidx.annotation.RequiresApi
import io.github.wi_wissen.goldfish.classroom.RemoteInput
import io.github.wi_wissen.goldfish.classroom.SpecialKey
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** The way to the text field in use, from Android 13 on. Android begins a new one whenever the app does. */
interface FieldConnection {
    /** Asks the app, so it may take a while. False: what is sent here is lost. */
    fun answers(): Boolean
    fun commit(text: String)
    fun send(event: KeyEvent)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AndroidConnection(private val connection: InputMethod.AccessibilityInputConnection) : FieldConnection {
    /** None of the text is asked for. Android answers null for a connection that is over. */
    override fun answers() = connection.getSurroundingText(0, 0, 0) != null
    override fun commit(text: String) = connection.commitText(text, 1, null)
    override fun send(event: KeyEvent) = connection.sendKeyEvent(event)
}

private fun AccessibilityService.fieldConnection(): FieldConnection? =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) null else inputMethod?.currentInputConnection?.let(::AndroidConnection)

/** Carries out what a teacher does who controls the tablet, through the accessibility service. */
class InputInjector(
    private val service: AccessibilityService,
    private val connection: () -> FieldConnection? = service::fieldConnection,
) {
    /** Not the main thread: an app in front that does not answer may hold up a question to it for seconds. */
    private val thread = HandlerThread("remote-input").apply { start() }
    private val hand = Handler(thread.looper)

    private val order = InputOrder({ millis, action -> hand.postDelayed(action, millis) }, SystemClock::uptimeMillis, ::hasField)
    private val target = TapTarget(service)
    private val search = Executors.newSingleThreadExecutor { Thread(it, "tap-target").apply { isDaemon = true } }

    /** What lies where the button went down: known by the time it is let go. */
    private class Pressed(val x: Int, val y: Int, val display: Int, val entry: CompletableFuture<AccessibilityNodeInfo?>)
    private var pressed: Pressed? = null

    /** Where the teacher's view comes from, so that is where clicks go. */
    @Volatile
    var display: Int = Display.DEFAULT_DISPLAY

    fun input(event: RemoteInput) {
        hand.post {
            when (event) {
                is RemoteInput.Press -> pressed = look(event.x, event.y)
                is RemoteInput.Tap -> tap(event.x, event.y, TAP_MS, AccessibilityAction.ACTION_CLICK)
                is RemoteInput.LongPress -> tap(event.x, event.y, LONG_PRESS_MS, AccessibilityAction.ACTION_LONG_CLICK)
                is RemoteInput.Swipe -> gesture(event.points.map { it.x to it.y }, event.points.last().atMs)
                is RemoteInput.Scroll -> scroll(event)
                is RemoteInput.Text -> order.typed { text(event.text) }
                is RemoteInput.Key -> if (event.key in EVERYWHERE) order.add { key(event) } else order.typed { key(event) }
            }
        }
    }

    /**
     * An app often begins the connection to a field twice after a tap. Until Android has told us of the second one we
     * still hold the first, and what is sent there is lost. So it has to answer.
     */
    private fun hasField() = connection()?.answers() ?: (focused() != null)

    private fun settle(node: AccessibilityNodeInfo, length: Int) {
        val step = order.step()
        val end = SystemClock.uptimeMillis() + SETTLE_MS
        val look = object : Runnable {
            override fun run() {
                if (!step.current) return
                val shown = node.refresh() && node.content().length == length
                if (shown || SystemClock.uptimeMillis() >= end) {
                    // The app may still have to draw what Enter then sends.
                    hand.postDelayed(step::done, FRAME_MS)
                } else {
                    hand.postDelayed(this, FRAME_MS)
                }
            }
        }
        hand.post(look)
    }

    private fun gesture(points: List<Pair<Int, Int>>, durationMs: Long) {
        val gesture = build(points, durationMs)
        order.touch(limit(durationMs)) { dispatch(gesture, it) }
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

    private fun limit(durationMs: Long) = durationMs.coerceAtMost(GestureDescription.getMaxGestureDuration()) + LOST_MS

    private fun dispatch(gesture: GestureDescription, step: InputOrder.Step) {
        val done = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(description: GestureDescription?) = step.done()
            override fun onCancelled(description: GestureDescription?) = step.done()
        }
        if (!service.dispatchGesture(gesture, done, hand)) step.done()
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
        order.touch(limit(durationMs)) { step ->
            val decided = AtomicBoolean()
            val begin = SystemClock.uptimeMillis()
            val instead = Runnable {
                if (step.current && decided.compareAndSet(false, true)) {
                    say("gesture", action, begin)
                    dispatch(gesture, step)
                }
            }
            hand.postDelayed(instead, if (action == AccessibilityAction.ACTION_LONG_CLICK) SEARCH_LONG_MS else SEARCH_MS)
            there.entry.thenAcceptAsync({ entry ->
                // Meanwhile another page may have come to the front, for example the lock page.
                if (entry == null || action !in entry.actionList || !target.isStillThere(entry, there.display, x, y)) {
                    hand.removeCallbacks(instead)
                    hand.postAtFrontOfQueue(instead)
                } else if (step.current && decided.compareAndSet(false, true)) {
                    hand.removeCallbacks(instead)
                    // No gesture after a refusal: an app that is slow says no as well, and may still do it.
                    entry.performAction(action.id)
                    say("click", action, begin)
                    hand.post(step::done)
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
        connection()?.let { return it.commit(text) }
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
        val connection = connection() ?: return false
        val code = KEY_CODES[event.key] ?: return false
        var meta = 0
        if (event.ctrl || event.key == SpecialKey.UNDO) meta = meta or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if (event.shift) meta = meta or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        val now = SystemClock.uptimeMillis()
        connection.send(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
        connection.send(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta))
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
        hand.post {
            typed = null
            pressed = null
            order.forget()
        }
    }

    fun close() {
        hand.post {
            search.shutdown()
            thread.quit() // what still waits is dropped: it would ask the search, which is over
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
        // Mostly the answer is there at once. On a slow tablet a late click is better than a gesture that does nothing.
        const val SEARCH_MS = 250L
        const val SEARCH_LONG_MS = LONG_PRESS_MS
        const val LOST_MS = 2_000L
        val EVERYWHERE = setOf(SpecialKey.BACK, SpecialKey.HOME, SpecialKey.RECENTS)
        const val TAG = "GuppyTap" // "setprop log.tag.GuppyTap DEBUG" tells how long the search takes
        const val MIN_MS = 20L
        const val SCROLL_DP = 90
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
