package io.github.wi_wissen.goldfish.bar

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.FrameLayout
import android.window.OnBackInvokedDispatcher
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.FilesActivity
import io.github.wi_wissen.goldfish.SettingsActivity
import io.github.wi_wissen.goldfish.TeacherActivity
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.capture.Questions
import io.github.wi_wissen.goldfish.classroom.ClassroomOverlay
import io.github.wi_wissen.goldfish.config.Style
import io.github.wi_wissen.goldfish.kiosk.ScreenRule
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.ui.Marks
import io.github.wi_wissen.goldfish.ui.MarksPill
import io.github.wi_wissen.goldfish.ui.NOTE_HEIGHT
import io.github.wi_wissen.goldfish.ui.SettingsSection
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.Tab
import io.github.wi_wissen.goldfish.ui.TopSheet
import io.github.wi_wissen.goldfish.ui.actions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.WindowInsets as ComposeInsets

/** Android's status bar as it stands on the screen now. [clock]: only the accessibility service can tell. */
data class Bar(val width: Int, val height: Int, val clock: Rect?, val cutouts: List<Rect>)

/**
 * Guppy's own instead of Android's notifications and quick settings, above every app: the app below is neither paused
 * nor changed. The start screen draws its bar itself, there is nothing of this.
 *
 * With the [service] a [TopStrip] lies over Android's bar and hears every pull. Without it no window of an app gets the
 * touches there, although it can be seen in the bar. So the marks stand in the bar, and a small tab for the finger hangs
 * below it. An app in full screen has no bar, and keeps its upper edge.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TopPanel(private val context: Context, private val graph: AppGraph, private val service: GuppyAccessibilityService?) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val manager = context.getSystemService(WindowManager::class.java)
    private val type = if (service != null) LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else LayoutParams.TYPE_APPLICATION_OVERLAY
    private val strip = service?.let { TopStrip(it) }
    private val bar = MutableStateFlow<Bar?>(null)
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val sheet = MutableStateFlow<Sheet?>(null)
    private val marks = Lasting("marks")
    private val tab = Lasting("tab")
    private var watcher: View? = null

    private val closing = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = close(atOnce = true)
    }

    private data class Shown(val bar: Bar?, val marks: Marks, val watched: Boolean)

    init {
        // The second one: "Home" and the recent apps.
        @Suppress("DEPRECATION")
        val events = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS) }
        ContextCompat.registerReceiver(context, closing, events, ContextCompat.RECEIVER_NOT_EXPORTED)
        if (service == null) watchInsets() else scope.launch {
            for (change in changes) {
                Questions.ask { listOfNotNull(look(service)) }?.let { bar.value = it.firstOrNull() }
                delay(CALM_MS) // windows change many times in a row
            }
        }
        val allowed = combine(graph.androidBar.isClosed, graph.kiosk.screen, graph.reset.status, graph.startBar, ::mayOpen).distinctUntilChanged()
        scope.launch { allowed.collect { if (!it) close(atOnce = true) } }
        val place = combine(allowed, sheet, bar) { may, sheet, bar -> bar.takeIf { may && sheet == null } }
        scope.launch { combine(place, marksToShow(), watched(), ::Shown).distinctUntilChanged().collect(::show) }
        windowsChanged()
    }

    private fun watched(): Flow<Boolean> =
        combine(graph.pupil.service.flatMapLatest { it?.state ?: flowOf(null) }, graph.capture.recording, ClassroomOverlay.Companion::showsNote)

    private fun marksToShow(): Flow<Marks> =
        combine(graph.blocks.active, graph.pupil.service.flatMapLatest { it?.state ?: flowOf(null) }, graph.notices.list) { blocks, pupil, notices ->
            Marks(blocks, pupil?.sign, notices.isNotEmpty())
        }

    // --- Where Android's bar is ---------------------------------------------------------------------

    /** From every event of the service: cheap, the question itself runs elsewhere. */
    fun windowsChanged() {
        changes.trySend(Unit)
    }

    /** Null while Android's status bar is hidden, or while something of Android itself asks for the person. */
    private fun look(service: GuppyAccessibilityService): Bar? {
        if (service.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return null // emergency calls, too
        val ofAndroid = service.windows.filter { it.type == AccessibilityWindowInfo.TYPE_SYSTEM }
        if (ofAndroid.any { it.isFocused }) return null // the power menu, a question
        for (window in ofAndroid) {
            val root = window.root ?: continue
            if (root.packageName != SYSTEM_UI) continue
            val clock = root.findAccessibilityNodeInfosByViewId("$SYSTEM_UI:id/clock").firstOrNull { it.isVisibleToUser } ?: continue
            val place = Rect().also(window::getBoundsInScreen)
            return Bar(place.width(), place.height(), Rect().also(clock::getBoundsInScreen), manager.maximumWindowMetrics.windowInsets.displayCutout?.boundingRects.orEmpty())
        }
        return null
    }

    /** Without the service: a window nobody sees or feels, which Android tells when the app in front hides the bar. */
    private fun watchInsets() {
        fun told(insets: WindowInsets) {
            val bars = WindowInsets.Type.statusBars()
            val height = insets.getInsetsIgnoringVisibility(bars).top
            bar.value = Bar(manager.maximumWindowMetrics.bounds.width(), height, null, insets.displayCutout?.boundingRects.orEmpty()).takeIf { insets.isVisible(bars) && height > 0 }
        }
        val view = object : View(context) {
            override fun onApplyWindowInsets(insets: WindowInsets) = insets.also(::told)

            /** The tablet was turned. */
            override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
                rootWindowInsets?.let(::told)
            }
        }
        val params = params("watcher", 1, LayoutParams.MATCH_PARENT, BESIDE or LayoutParams.FLAG_NOT_TOUCHABLE).apply { alpha = 0f }
        if (attempt("watcher") { manager.addView(view, params) }) watcher = view
    }

    // --- What stands above the app ------------------------------------------------------------------

    private var marksPlace: Rect? = null

    private fun show(shown: Shown) {
        val bar = shown.bar
        strip?.run { if (bar == null) hide() else show(bar.height, ::touched) }
        // While somebody watches, "Fernansicht aktiv" is the way in.
        val hangs = bar != null && service == null && !shown.watched
        tab.show(Unit.takeIf { hangs }, { params("tab", LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, BESIDE).apply { y = bar!!.height } }) { Tab { open(BOTH) } }
        val place = if (bar == null || shown.marks.count == 0) null else {
            val density = context.resources.displayMetrics.density
            val size = Rect(0, 0, marksWidth(shown.marks.count, density), minOf((MARKS_DP * density).toInt(), bar.height))
            marksPlace(bar, size, (8 * density).toInt())
        }
        marksPlace = place
        marks.show(place?.let { it to shown.marks }, { params("marks", place!!.width(), place.height(), BESIDE or LayoutParams.FLAG_NOT_TOUCHABLE).at(place) }) { MarksPill(shown.marks) }
    }

    private fun touched(side: Side, x: Float?) {
        val onMarks = x != null && marksPlace?.let { x >= it.left && x <= it.right } == true
        open(setOf(if (onMarks) Side.CONTROLS else side))
    }

    /** A window that stays for as long as [what] it shows is the same. */
    private inner class Lasting(private val name: String) {
        private var what: Any? = null
        private var there: Pair<View, OverlayOwner>? = null

        fun show(what: Any?, params: () -> LayoutParams, content: @Composable () -> Unit) {
            if (what == this.what) return
            this.what = what
            there?.let { (view, owner) ->
                owner.end()
                runCatching { manager.removeView(view) }
            }
            there = null
            if (what == null) return
            val (view, owner) = overlayView(context, graph, content)
            if (attempt(name) { manager.addView(view, params()) }) there = view to owner else owner.end()
        }

        fun hide() = show(null, { LayoutParams() }) { }
    }

    private fun params(name: String, width: Int, height: Int, flags: Int) =
        LayoutParams(width, height, type, flags or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT).apply {
            gravity = if (width == 1) Gravity.TOP or Gravity.START else Gravity.TOP or Gravity.CENTER_HORIZONTAL
            fitInsetsTypes = 0
            title = "Guppy $name"
        }

    private fun LayoutParams.at(place: Rect) = apply {
        @SuppressLint("RtlHardcoded") // the place comes from the screen
        gravity = Gravity.TOP or Gravity.LEFT
        x = place.left
        y = place.top
    }

    // --- The sheet ----------------------------------------------------------------------------------

    /** Closes one that is open. False: not now. */
    fun open(sides: Set<Side>): Boolean {
        if (!mayOpen(graph.androidBar.isClosed.value, graph.kiosk.screen.value, graph.reset.status.value, graph.startBar.value)) return false
        if (sheet.value != null) {
            close()
            return true
        }
        graph.notices.hide() // the card lies where the sheet comes
        val shown = MutableStateFlow(true)
        val (view, owner) = overlayView(context, graph) { Content(sides, shown) }
        val frame = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
                if (event.action == KeyEvent.ACTION_UP) close()
                return true
            }

            override fun onAttachedToWindow() {
                super.onAttachedToWindow()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { close() }
                }
            }
        }
        owner.belongsTo(frame)
        frame.addView(view)
        // The keyboard of the app below stays where it is.
        val params = params(sides.sorted().joinToString(" ", "sheet "), LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, LayoutParams.FLAG_ALT_FOCUSABLE_IM)
        if (!attempt("sheet") { manager.addView(frame, params) }) {
            owner.end()
            return false
        }
        sheet.value = Sheet(frame, owner, shown)
        graph.overlays.overlay.value?.noteToFront()
        return true
    }

    private class Sheet(val view: View, val owner: OverlayOwner, val shown: MutableStateFlow<Boolean>)

    /** [atOnce]: without its motion, the screen shows something else already. */
    fun close(atOnce: Boolean = false) {
        val old = sheet.value ?: return
        if (atOnce) return remove(old)
        old.shown.value = false
    }

    private fun remove(old: Sheet) {
        if (!sheet.compareAndSet(old, null)) return
        old.owner.end()
        runCatching { manager.removeView(old.view) }
    }

    @Composable
    private fun Content(sides: Set<Side>, shown: StateFlow<Boolean>) {
        val open by shown.collectAsState()
        val watched by remember { watched() }.collectAsState(true)
        val actions = remember { actions() }
        // Android 16 tells windows of the service nothing about its bar.
        val known = remember { bar.value?.height ?: 0 }
        val top = with(LocalDensity.current) { maxOf(known, ComposeInsets.safeDrawing.getTop(this)).toDp() } + if (watched) NOTE_HEIGHT else 0.dp
        TopSheet(open, sides, panelState(graph), actions, ::close, top) { PanelNotices(graph, ::close) }
        LaunchedEffect(open) {
            if (open) return@LaunchedEffect
            delay(MOTION_MS)
            sheet.value?.let(::remove)
        }
    }

    private fun actions() = StartActions(
        files = { start(FilesActivity::class.java) },
        classroom = { start(TeacherActivity::class.java) },
        settings = { start(SettingsActivity::class.java) },
        signOut = {
            if (graph.ownAccount.isHere) graph.leaveAccount()
            else start(SettingsActivity::class.java) { putExtra(SettingsActivity.SECTION, SettingsSection.ACCOUNT.name).putExtra(SettingsActivity.SIGN_OUT, true) }
        },
        raise = { graph.pupil.service.value?.setSign(it) },
        controls = graph.controls.actions(),
        dark = { on -> graph.look.change { it.with(if (on) Style.DARK else Style.LIGHT) } },
    )

    private fun start(page: Class<*>, extras: Intent.() -> Unit = {}) =
        context.startActivity(Intent(context, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply(extras))

    private fun attempt(what: String, action: () -> Unit): Boolean = try {
        action()
        true
    } catch (e: RuntimeException) {
        Log.w("Guppy", "no $what at the top: ${e.javaClass.simpleName}")
        false
    }

    fun end() {
        scope.cancel()
        runCatching { context.unregisterReceiver(closing) }
        close(atOnce = true)
        marks.hide()
        tab.hide()
        strip?.hide()
        watcher?.let { runCatching { manager.removeView(it) } }
    }

    companion object {
        val BOTH = setOf(Side.NOTICES, Side.CONTROLS)
        private const val SYSTEM_UI = "com.android.systemui"
        private const val CALM_MS = 60L
        private const val MOTION_MS = 350L
        private const val MARKS_DP = 20
        private const val MARK_DP = 19

        // Touches beside the window go to the app below, and the app keeps the keyboard.
        private const val BESIDE = LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL

        /** Not over the lock page, the teacher's screen or a reset. The start screen has the same in its own page. */
        fun mayOpen(closed: Boolean, rule: ScreenRule, reset: ResetState, startScreen: Boolean) =
            closed && !startScreen && !rule.held && !rule.covered && reset is ResetState.Idle

        fun marksWidth(count: Int, density: Float) = ((count * MARK_DP + 12) * density).toInt()

        /** Right of the clock, or in the middle where nobody knows the clock, and past a camera that is in the way. */
        fun marksPlace(bar: Bar, size: Rect, gap: Int): Rect {
            val clock = bar.clock
            val left = if (clock == null) (bar.width - size.width()) / 2 else clock.right + gap
            val place = Rect(size).apply { offsetTo(left, (clock?.centerY() ?: (bar.height / 2)) - size.height() / 2) }
            bar.cutouts.sortedBy { it.left }.forEach { if (Rect.intersects(place, it)) place.offsetTo(it.right + gap, place.top) }
            return place
        }
    }
}
