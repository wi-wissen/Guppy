package io.github.wi_wissen.goldfish.classroom

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.compose.ui.res.stringResource
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.capture.monitors
import io.github.wi_wissen.goldfish.isDark
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.ui.CoverScreen
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.LockScreen
import io.github.wi_wissen.goldfish.ui.NoticeActions
import io.github.wi_wissen.goldfish.ui.NoticeCard
import io.github.wi_wissen.goldfish.ui.RebootNotice
import io.github.wi_wissen.goldfish.ui.ShownScreen
import io.github.wi_wissen.goldfish.ui.ShownWindow
import io.github.wi_wissen.goldfish.ui.SignMenu
import io.github.wi_wissen.goldfish.ui.ViewedPill
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * What stands above every app: "Fernansicht aktiv" with "Melden", the notice before a restart, and the window
 * with the teacher's screen. Android hides the windows of an accessibility service nowhere. Those of an app it hides
 * above some of its own pages, so without the [service] [showsNoteIn] looks whether the note is to be seen.
 *
 * All of it is on a connected monitor as well, and there also the lock page, the cover of a reset and the teacher's
 * screen in full: on the tablet these are the home screen, but whether Android shows that on a monitor is its choice.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ClassroomOverlay(private val context: Context, private val graph: AppGraph, val service: GuppyAccessibilityService?) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val type = if (service != null) LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else LayoutParams.TYPE_APPLICATION_OVERLAY
    private val tablet = Screen(context, isMonitor = false)
    private val monitors = mutableMapOf<Int, Screen>()

    /**
     * Android did not take a window on the tablet, so perhaps the note is missing. It does so when the service was switched
     * off a moment ago and the app has not been told yet. Soon another overlay follows, see [Overlays].
     */
    @Volatile
    private var refused = false

    private data class Wanted(val note: Boolean, val window: Boolean, val cover: Boolean, val card: Boolean) {
        val any get() = note || window || cover || card
    }

    init {
        val state = graph.pupil.service.flatMapLatest { it?.state ?: flowOf(null) }
        val note = combine(state, graph.pupil.rebootNotice, graph.capture.recording, graph.updateNotice) { pupil, notice, recording, updating -> showsNote(pupil, recording) || notice != null || updating }
        val window = graph.pupil.service.flatMapLatest { it?.shown ?: flowOf(null) }.map { it?.mode == ShowMode.WINDOW }
        val cover = graph.kiosk.screen.map { it.held || it.covered }
        scope.launch {
            graph.teacher.classroom.flatMapLatest { it?.show?.state ?: flowOf(null) }.map { it?.active == true }.distinctUntilChanged().collect(::keepOn)
        }
        scope.launch {
            combine(note, window, cover, graph.notices.card.map { it != null }, ::Wanted).distinctUntilChanged().collectLatest { wanted ->
                do {
                    refused = !tablet.show(wanted)
                    followMonitors(wanted)
                    delay(LOOK_MS)
                } while (wanted.any || refused)
            }
        }
    }

    /** Nothing to see. While the own screen is shown to the class it stays on, whatever app is in front, as for a video. */
    private var light: View? = null

    private fun keepOn(on: Boolean) {
        if (on == (light != null)) return
        val manager = context.getSystemService(WindowManager::class.java)
        try {
            if (on) {
                val flags = LayoutParams.FLAG_KEEP_SCREEN_ON or LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE
                val view = View(context)
                manager.addView(view, LayoutParams(1, 1, type, flags, PixelFormat.TRANSLUCENT))
                light = view
            } else {
                light?.let(manager::removeView)
                light = null
            }
        } catch (e: RuntimeException) {
            Log.w("Guppy", "the screen is not kept on: ${e.javaClass.simpleName}")
        }
    }

    /**
     * Only monitors with a picture of their own. The others repeat the tablet and its notes, and a window there would
     * end that. Without the service nobody knows which they are; the lock page comes there as a page of its own then
     * ([AppGraph.showHome]), and no teacher sees the picture of a monitor.
     *
     * A cover stays as long as it is wanted: when a reset ends the app below it, Android tells at once that nothing is open
     * there, but can leave the last picture of that app on the monitor for some seconds.
     */
    private suspend fun followMonitors(wanted: Wanted) {
        if (service == null) return
        val open = if (wanted.any) service.monitorsWithWindows() ?: return else emptyMap()
        val covered = if (!wanted.cover) emptyMap() else {
            context.getSystemService(DisplayManager::class.java).monitors().associateBy { it.displayId }.filterKeys { it in monitors }
        }
        val used = covered + open
        monitors.keys.filter { it !in used }.forEach { monitors.remove(it)?.close() }
        used.forEach { (id, display) ->
            val screen = monitors.getOrPut(id) { Screen(service.createDisplayContext(display), isMonitor = true) }
            if (!screen.show(wanted)) monitors.remove(id)?.close() // it was unplugged at this moment
        }
    }

    /** What the note looks like now, null: it is not drawn yet. */
    val note: StateFlow<Note?> get() = drawn
    private val drawn = MutableStateFlow<Note?>(null)

    class Note(private val mark: NoteMark, private val view: View, private val left: Int, private val top: Int) {
        fun isIn(frame: Frame): Boolean {
            val window = IntArray(2).also(view::getLocationOnScreen)
            return mark.isIn(frame, window[0] + left, window[1] + top)
        }
    }

    /** Can whoever sits in front of the tablet read in this picture of it that somebody watches? */
    fun showsNoteIn(frame: Frame): Boolean = if (service != null) !refused else drawn.value?.isIn(frame) == true

    /** Something else of Guppy lies above the apps now, and the note must not be below it. [then]: it is there, if there is one. */
    fun noteToFront(then: () -> Unit = {}) = tablet.noteToFront(then)

    fun close() {
        scope.cancel()
        keepOn(false)
        tablet.close()
        monitors.values.forEach { it.close() }
        monitors.clear()
    }

    /** The windows of this app on one display. */
    private inner class Screen(private val context: Context, private val isMonitor: Boolean) {
        private val manager = context.getSystemService(WindowManager::class.java)
        private val pill = Window("note") { Pill(isMonitor) }
        private val shown: Window = Window("picture") { Shown { x, y -> moveShown(x, y) } }
        private val cover = Window("cover") { Cover() }
        private val card = Window("card") { Card() }

        /** False: Android does not take windows for this display now. What is there already stays, so it may be asked again. */
        fun show(wanted: Wanted): Boolean = try {
            if (isMonitor) {
                // The newest window lies above the others, and nothing may hide the note.
                if (wanted.cover && !cover.isThere) listOf(shown, card, pill).forEach { it.show(false, ::pillPlace) }
                cover.show(wanted.cover, ::coverPlace)
            }
            shown.show(wanted.window, ::windowPlace)
            card.show(wanted.card, ::cardPlace)
            pill.show(wanted.note, ::pillPlace)
            true
        } catch (e: RuntimeException) {
            Log.w("Guppy", "no window on this display: ${e.javaClass.simpleName}")
            false
        }

        fun close() {
            listOf(pill, card, shown, cover).forEach { window -> runCatching { window.show(false, ::pillPlace) } }
        }

        fun noteToFront(then: () -> Unit) = pill.toFront(::pillPlace, then)

        private fun moveShown(x: Float, y: Float) = shown.move(x, y)

        private fun place(width: Int, height: Int, flags: Int) =
            LayoutParams(width, height, type, flags, PixelFormat.TRANSLUCENT)

        private fun pillPlace() = place(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, BESIDE).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        }

        /** Below the note, which must stay readable. */
        private fun cardPlace() = pillPlace().apply { y = (48 * context.resources.displayMetrics.density).roundToInt() }

        /** Takes the touches and the keyboard as well. */
        private fun coverPlace() = place(
            LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        ).apply { fitInsetsTypes = 0 }

        private fun windowPlace(): LayoutParams {
            val metrics = context.resources.displayMetrics
            val width = (minOf(metrics.widthPixels, metrics.heightPixels) * 0.7f).roundToInt()
            return place(width, width * 10 / 16 + (48 * metrics.density).roundToInt(), BESIDE).apply {
                gravity = Gravity.TOP or Gravity.START
                x = metrics.widthPixels - width - (16 * metrics.density).roundToInt()
                y = (56 * metrics.density).roundToInt()
            }
        }

        /** A Compose view in a window of its own, which needs what an activity otherwise provides. */
        private inner class Window(private val name: String, private val content: @Composable () -> Unit) {
            private var view: ComposeView? = null
            private var owner: Owner? = null

            /** Stays until its successor is drawn, so that the note is never missing. */
            private var former: (() -> Unit)? = null
            val isThere get() = view != null

            fun show(visible: Boolean, place: () -> LayoutParams) {
                if (visible == (view != null)) return
                if (!visible) {
                    former?.invoke()
                    val old = view
                    view = null
                    owner?.end()
                    owner = null
                    manager.removeView(old)
                    return
                }
                val owner = Owner()
                val view = ComposeView(context).apply {
                    setViewTreeLifecycleOwner(owner)
                    setViewTreeSavedStateRegistryOwner(owner)
                    setContent {
                        val look by graph.look.current.collectAsState()
                        GuppyTheme(look.isDark(), look.seed) { content() }
                    }
                }
                manager.addView(view, place().apply { title = "Guppy $name" })
                this.owner = owner
                this.view = view
            }

            fun toFront(place: () -> LayoutParams, then: () -> Unit) {
                val old = view ?: return then()
                try {
                    if (service == null) { // the picture is compared with the one note there is
                        show(false, place)
                        show(true, place)
                        return then()
                    }
                    former?.invoke()
                    val oldOwner = owner
                    view = null
                    try {
                        show(true, place)
                    } catch (e: RuntimeException) {
                        view = old // it is still there, only not in front
                        throw e
                    }
                    former = {
                        former = null
                        oldOwner?.end()
                        manager.removeView(old)
                    }
                    view?.let { new ->
                        new.doOnPreDraw {
                            new.post {
                                if (view === new) former?.invoke()
                                then()
                            }
                        }
                    }
                } catch (e: RuntimeException) {
                    refused = true // no picture until it is there again
                    Log.w("Guppy", "the note is not in front: ${e.javaClass.simpleName}")
                }
            }

            fun move(dx: Float, dy: Float) {
                val view = view ?: return
                val place = view.layoutParams as LayoutParams
                val metrics = context.resources.displayMetrics
                place.x = (place.x + dx.roundToInt()).coerceIn(0, maxOf(0, metrics.widthPixels - view.width))
                place.y = (place.y + dy.roundToInt()).coerceIn(0, maxOf(0, metrics.heightPixels - view.height))
                manager.updateViewLayout(view, place)
            }
        }
    }

    /** Keeps [drawn] up to date: the note as it is drawn, and where. */
    @Composable
    private fun Watched(vararg looks: Any?, content: @Composable () -> Unit) {
        val view = LocalView.current
        val layer = rememberGraphicsLayer()
        var place by remember { mutableStateOf<Rect?>(null) }
        Box(
            Modifier.onGloballyPositioned { place = it.boundsInRoot() }.drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            },
        ) { content() }
        LaunchedEffect(place, *looks) {
            drawn.value = null
            val at = place?.takeIf { !it.isEmpty } ?: return@LaunchedEffect
            repeat(2) { withFrameNanos { } } // until it is drawn
            val bitmap = layer.toImageBitmap().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            drawn.value = Note(NoteMark(pixels, bitmap.width, bitmap.height), view, at.left.roundToInt(), at.top.roundToInt())
        }
        DisposableEffect(Unit) { onDispose { drawn.value = null } }
    }

    @Composable
    private fun Pill(isMonitor: Boolean) {
        val pupil by graph.pupil.service.collectAsStateWithLifecycle()
        val notice by graph.pupil.rebootNotice.collectAsStateWithLifecycle()
        var open by remember { mutableStateOf(false) }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            notice?.let { RebootNotice(stringResource(R.string.reboot_notice, it.toString())) }
            val updating by graph.updateNotice.collectAsStateWithLifecycle()
            if (updating) RebootNotice(stringResource(R.string.update_notice))
            val current = pupil ?: return@Column
            val state by current.state.collectAsStateWithLifecycle()
            val recording by graph.capture.recording.collectAsStateWithLifecycle()
            if (!showsNote(state, recording)) return@Column
            // The whole view has "Melden" as well. Where it cannot open, and on a monitor, there is the small menu.
            val touched = { if (isMonitor || !graph.openPanel()) open = !open }
            if (service != null || isMonitor) {
                ViewedPill(state.controlled, state.sign, touched)
            } else {
                Watched(state.controlled, state.sign) { ViewedPill(state.controlled, state.sign, touched) }
            }
            if (open && state.connected) { // a sign needs somebody who sees it
                SignMenu(state.sign, state.blocks) {
                    current.setSign(it)
                    open = false
                }
            }
        }
    }

    @Composable
    private fun Shown(move: (Float, Float) -> Unit) {
        val pupil by graph.pupil.service.collectAsStateWithLifecycle()
        val current = pupil ?: return
        val picture by current.shown.collectAsStateWithLifecycle()
        picture?.let {
            ShownWindow(it, Modifier.pointerInput(Unit) { detectDragGestures { _, by -> move(by.x, by.y) } }, current::closeShownWindow)
        }
    }

    /** What an app the school allows wants to say. */
    @Composable
    private fun Card() {
        val current by graph.notices.card.collectAsStateWithLifecycle()
        val notice = current ?: return
        val app = remember(notice.app) { graph.catalog.noticeApp(notice.app) }
        key(notice.key) {
            NoticeCard(notice, app, NoticeActions(graph.notices::open, graph.notices::press) { graph.notices.hide(it.key) })
        }
    }

    /** The same pages as on the home screen. The way out of a tablet that is stuck is there, not here. */
    @Composable
    private fun Cover() {
        val reset by graph.reset.status.collectAsStateWithLifecycle()
        val rule by graph.kiosk.screen.collectAsStateWithLifecycle()
        val pupil by graph.pupil.service.collectAsStateWithLifecycle()
        val picture by (pupil?.shown ?: NOTHING).collectAsStateWithLifecycle()
        val running = reset as? ResetState.Running
        val shown = picture?.takeIf { rule.showing && it.mode == ShowMode.FULLSCREEN }
        when {
            running != null -> CoverScreen(running)
            shown != null && !rule.covered -> ShownScreen(shown)
            else -> LockScreen()
        }
    }

    companion object {
        /** Android tells nobody when a monitor gets a picture of its own. */
        private const val LOOK_MS = 1_000L

        // Touches beside the window go to the app below, and the app keeps the keyboard.
        private const val BESIDE = LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        private val NOTHING = MutableStateFlow<ShownPicture?>(null)

        /** Whoever can be seen must know it: also in a large view without an overview, and until the recording has ended. */
        fun showsNote(pupil: PupilState?, recording: Boolean): Boolean = recording || pupil?.viewed == true
    }

    private class Owner : LifecycleOwner, SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

        init {
            saved.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun end() {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }
}
