package io.github.wi_wissen.goldfish.capture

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
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.FrameLayout
import android.window.OnBackInvokedDispatcher
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.wi_wissen.goldfish.ui.NoticeSheet
import io.github.wi_wissen.goldfish.ui.NoticeApp
import io.github.wi_wissen.goldfish.ui.NoticeActions
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.FilesActivity
import io.github.wi_wissen.goldfish.SettingsActivity
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.config.Style
import io.github.wi_wissen.goldfish.controls.ControlsState
import io.github.wi_wissen.goldfish.kiosk.ScreenRule
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.ui.BarMarks
import io.github.wi_wissen.goldfish.ui.SettingsSection
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.TopSheet
import io.github.wi_wissen.goldfish.ui.actions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Android's status bar as it stands on the screen now. */
data class Bar(val height: Int, val clock: Rect?, val cutouts: List<Rect>)

/**
 * Guppy's own instead of Android's notifications and quick settings, above every app: the app below is neither paused
 * nor changed. Only while Android's status bar is visible, so an app in full screen keeps its upper edge.
 */
class TopPanel(private val service: GuppyAccessibilityService, private val graph: AppGraph) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val manager = service.getSystemService(WindowManager::class.java)
    private val strip = TopStrip(service)
    private val bar = MutableStateFlow<Bar?>(null)
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val marksShown = MutableStateFlow(false)

    /** The start screen need not show them once more. */
    val hasMarks: StateFlow<Boolean> = marksShown.asStateFlow()

    private var sheet: Sheet? = null
    private var marks: Pair<View, OverlayOwner>? = null
    private var marksPlace: Rect? = null

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = close(atOnce = true)
    }

    init {
        ContextCompat.registerReceiver(service, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch {
            for (change in changes) {
                Questions.ask { listOfNotNull(look()) }?.let { bar.value = it.firstOrNull() }
                delay(CALM_MS) // windows change many times in a row
            }
        }
        scope.launch {
            combine(graph.settingsGuard.isStatusBarClosed, graph.kiosk.screen, graph.reset.status, graph.desktop.state, bar) { closed, rule, reset, desktop, bar ->
                bar.takeIf { mayOpen(closed, rule, reset) && !desktop.active }
            }.combine(graph.blocks.active, ::Pair).distinctUntilChanged().collect { (bar, blocks) -> show(bar, blocks) }
        }
        windowsChanged()
    }

    /** From every event of the service: cheap, the question itself runs elsewhere. */
    fun windowsChanged() {
        changes.trySend(Unit)
    }

    /** Null while Android's status bar is hidden, or while something of Android itself asks for the person. */
    private fun look(): Bar? {
        if (service.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return null // emergency calls, too
        val ofAndroid = service.windows.filter { it.type == AccessibilityWindowInfo.TYPE_SYSTEM }
        if (ofAndroid.any { it.isFocused }) return null // the power menu, a question
        for (window in ofAndroid) {
            val root = window.root ?: continue
            if (root.packageName != SYSTEM_UI) continue
            val clock = root.findAccessibilityNodeInfosByViewId("$SYSTEM_UI:id/clock").firstOrNull { it.isVisibleToUser } ?: continue
            val place = Rect().also(window::getBoundsInScreen)
            return Bar(place.height(), Rect().also(clock::getBoundsInScreen), manager.maximumWindowMetrics.windowInsets.displayCutout?.boundingRects.orEmpty())
        }
        return null
    }

    private fun show(bar: Bar?, blocks: Set<Block>) {
        if (bar == null) {
            strip.hide()
            showMarks(null, blocks)
            close(atOnce = true)
            return
        }
        strip.show(bar.height, ::touched)
        showMarks(bar.takeIf { blocks.isNotEmpty() }, blocks)
    }

    private fun touched(side: Side, x: Float?) {
        val onMarks = x != null && marksPlace?.let { x >= it.left && x <= it.right } == true
        open(if (onMarks) Side.CONTROLS else side)
    }

    // --- The marks of the blocks beside the clock ----------------------------------------------------

    private var marksOf: Pair<Bar, Set<Block>>? = null

    private fun showMarks(bar: Bar?, blocks: Set<Block>) {
        val clock = bar?.clock
        val wanted = if (clock == null) null else bar to blocks
        if (wanted == marksOf) return
        marksOf = wanted
        marks?.let { (view, owner) ->
            owner.end()
            runCatching { manager.removeView(view) }
        }
        marks = null
        marksPlace = null
        marksShown.value = false
        if (wanted == null || clock == null) return
        val density = service.resources.displayMetrics.density
        val size = marksWidth(blocks.size, density)
        val place = marksPlace(clock, bar.cutouts, size, (MARKS_DP * density).toInt(), (8 * density).toInt())
        val (view, owner) = overlayView(service, graph) { BarMarks(blocks) }
        val params = LayoutParams(
            place.width(), place.height(), LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            @SuppressLint("RtlHardcoded") // the place comes from the screen
            gravity = Gravity.TOP or Gravity.LEFT
            x = place.left
            y = place.top
            fitInsetsTypes = 0
            title = "Guppy marks"
        }
        if (!attempt("marks") { manager.addView(view, params) }) return owner.end()
        marks = view to owner
        marksPlace = place
        marksShown.value = true
    }

    // --- The sheet -------------------------------------------------------------------------------

    /** False: not now. The start screen has its own sheet for when this service does not run. */
    fun open(side: Side): Boolean {
        val rule = graph.kiosk.screen.value
        if (!mayOpen(graph.settingsGuard.isStatusBarClosed.value, rule, graph.reset.status.value)) return false
        sheet?.let {
            close()
            return true
        }
        graph.notices.hide() // the card lies where the panel comes
        val shown = MutableStateFlow(true)
        val (view, owner) = overlayView(service, graph) { Content(side, shown) }
        val frame = object : FrameLayout(service) {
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
        frame.addView(view)
        val params = LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // The keyboard of the app below stays where it is.
            LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS or LayoutParams.FLAG_ALT_FOCUSABLE_IM,
            PixelFormat.TRANSLUCENT,
        ).apply { title = "Guppy sheet" }
        if (!attempt("sheet") { manager.addView(frame, params) }) {
            owner.end()
            return false
        }
        sheet = Sheet(frame, owner, shown)
        return true
    }

    private class Sheet(val view: View, val owner: OverlayOwner, val shown: MutableStateFlow<Boolean>)

    /** [atOnce]: without its motion, the screen shows something else already. */
    fun close(atOnce: Boolean = false) {
        val old = sheet ?: return
        if (atOnce) return remove(old)
        old.shown.value = false
    }

    private fun remove(old: Sheet) {
        if (sheet !== old) return
        sheet = null
        old.owner.end()
        runCatching { manager.removeView(old.view) }
    }

    @Composable
    private fun Content(side: Side, shown: StateFlow<Boolean>) {
        val open by shown.collectAsState()
        val controls by graph.controls.state.collectAsState(ControlsState())
        val session by graph.files.session.collectAsState()
        val pass by graph.server.teacherPass.collectAsState()
        val blocks by graph.blocks.active.collectAsState()
        val rule by graph.kiosk.screen.collectAsState()
        val files by produceState(false) { value = withContext(Dispatchers.IO) { graph.files.services.isNotEmpty() } }
        val state = StartState(
            deviceName = "", files = files, user = session?.user ?: pass?.user, controls = controls, blocks = blocks, settings = rule.kiosk == null,
            canBeDark = graph.control.canSetNight,
        )
        val actions = remember { actions() }
        val notices by graph.notices.list.collectAsState()
        val names = remember { mutableStateMapOf<String, NoticeApp>() }
        LaunchedEffect(notices) {
            for (app in notices.map { it.app }.toSet() - names.keys) names[app] = withContext(Dispatchers.IO) { graph.catalog.noticeApp(app) }
        }
        TopSheet(open, side, state, actions, ::close) {
            NoticeSheet(
                notices, { names[it] ?: NoticeApp("", null) },
                // What it opens, or the page its button leads to, is behind the panel.
                NoticeActions({ graph.notices.open(it); close() }, { notice, action -> graph.notices.press(notice, action); close() }, graph.notices::dismiss),
                graph.notices::dismissAll,
            )
        }
        LaunchedEffect(open) {
            if (open) return@LaunchedEffect
            delay(MOTION_MS)
            sheet?.let(::remove)
        }
    }

    private fun actions() = StartActions(
        files = { start(FilesActivity::class.java) },
        settings = { start(SettingsActivity::class.java) },
        signOut = { start(SettingsActivity::class.java) { putExtra(SettingsActivity.SECTION, SettingsSection.ACCOUNT.name).putExtra(SettingsActivity.SIGN_OUT, true) } },
        controls = graph.controls.actions(),
        dark = { on -> graph.look.change { it.with(if (on) Style.DARK else Style.LIGHT) } },
    )

    private fun start(page: Class<*>, extras: Intent.() -> Unit = {}) =
        service.startActivity(Intent(service, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply(extras))

    private fun attempt(what: String, action: () -> Unit): Boolean = try {
        action()
        true
    } catch (e: RuntimeException) {
        Log.w("Guppy", "no $what at the top: ${e.javaClass.simpleName}")
        false
    }

    fun end() {
        scope.cancel()
        runCatching { service.unregisterReceiver(screenOff) }
        close(atOnce = true)
        showMarks(null, emptySet())
        strip.hide()
    }

    companion object {
        private const val SYSTEM_UI = "com.android.systemui"
        private const val CALM_MS = 60L
        private const val MOTION_MS = 350L
        const val MARKS_DP = 20
        const val MARK_DP = 19

        /** Not over the lock page, the teacher's screen or a reset. */
        fun mayOpen(closed: Boolean, rule: ScreenRule, reset: ResetState) = closed && !rule.held && !rule.covered && reset is ResetState.Idle

        fun marksWidth(count: Int, density: Float) = ((count * MARK_DP + 12) * density).toInt()

        /** Right of the clock, and past a camera that is in the way. */
        fun marksPlace(clock: Rect, cutouts: List<Rect>, width: Int, height: Int, gap: Int): Rect {
            val place = Rect(0, 0, width, height).apply { offsetTo(clock.right + gap, clock.centerY() - height / 2) }
            cutouts.sortedBy { it.left }.forEach { if (Rect.intersects(place, it)) place.offsetTo(it.right + gap, place.top) }
            return place
        }
    }
}
