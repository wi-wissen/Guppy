package io.github.wi_wissen.goldfish.classroom

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.RebootNotice
import io.github.wi_wissen.goldfish.ui.ShownWindow
import io.github.wi_wissen.goldfish.ui.SignMenu
import io.github.wi_wissen.goldfish.ui.ViewedPill
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * What stands above every app: "Fernansicht aktiv" with "Melden", the notice before a restart, and the window
 * with the teacher's screen. An accessibility service may put windows there without a further right.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ClassroomOverlay(private val service: AccessibilityService, private val graph: AppGraph) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val manager = service.getSystemService(WindowManager::class.java)
    private val pill = Window { Pill() }
    private val shown = Window { Shown() }

    init {
        val state = graph.pupil.service.flatMapLatest { it?.state ?: flowOf(null) }
        scope.launch {
            combine(state, graph.pupil.rebootNotice, graph.capture.recording) { pupil, notice, recording -> showsNote(pupil, recording) || notice != null }
                .distinctUntilChanged().collect { pill.show(it, pillPlace()) }
        }
        scope.launch {
            graph.pupil.service.flatMapLatest { it?.shown ?: flowOf(null) }
                .map { it?.mode == ShowMode.WINDOW }
                .distinctUntilChanged().collect { shown.show(it, windowPlace()) }
        }
    }

    fun close() {
        scope.cancel()
        pill.show(false, pillPlace())
        shown.show(false, windowPlace())
    }

    private fun place(width: Int, height: Int) = LayoutParams(
        width,
        height,
        LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        // Touches beside the window go to the app below, and the app keeps the keyboard.
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
        PixelFormat.TRANSLUCENT,
    )

    private fun pillPlace() = place(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
    }

    private fun windowPlace(): LayoutParams {
        val metrics = service.resources.displayMetrics
        val width = (minOf(metrics.widthPixels, metrics.heightPixels) * 0.7f).roundToInt()
        return place(width, width * 10 / 16 + (48 * metrics.density).roundToInt()).apply {
            gravity = Gravity.TOP or Gravity.START
            x = metrics.widthPixels - width - (16 * metrics.density).roundToInt()
            y = (56 * metrics.density).roundToInt()
        }
    }

    @Composable
    private fun Pill() {
        val pupil by graph.pupil.service.collectAsStateWithLifecycle()
        val notice by graph.pupil.rebootNotice.collectAsStateWithLifecycle()
        var open by remember { mutableStateOf(false) }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            notice?.let { RebootNotice(it) }
            val current = pupil ?: return@Column
            val state by current.state.collectAsStateWithLifecycle()
            val recording by graph.capture.recording.collectAsStateWithLifecycle()
            if (!showsNote(state, recording)) return@Column
            ViewedPill(state.controlled, state.sign) { open = !open }
            if (open && state.connected) { // a sign needs somebody who sees it
                SignMenu(state.sign, state.blocks) {
                    current.setSign(it)
                    open = false
                }
            }
        }
    }

    @Composable
    private fun Shown() {
        val pupil by graph.pupil.service.collectAsStateWithLifecycle()
        val current = pupil ?: return
        val picture by current.shown.collectAsStateWithLifecycle()
        picture?.let {
            ShownWindow(it, Modifier.pointerInput(Unit) { detectDragGestures { _, by -> shown.move(by.x, by.y) } }, current::closeShownWindow)
        }
    }

    /** A Compose view in a window of its own, which needs what an activity otherwise provides. */
    private inner class Window(private val content: @Composable () -> Unit) {
        private var view: ComposeView? = null
        private var owner: Owner? = null

        fun show(visible: Boolean, place: LayoutParams) {
            if (visible == (view != null)) return
            if (!visible) {
                manager.removeView(view)
                owner?.end()
                view = null
                owner = null
                return
            }
            val owner = Owner()
            val view = ComposeView(service).apply {
                setViewTreeLifecycleOwner(owner)
                setViewTreeSavedStateRegistryOwner(owner)
                setContent { GuppyTheme { content() } }
            }
            manager.addView(view, place)
            this.owner = owner
            this.view = view
        }

        fun move(dx: Float, dy: Float) {
            val view = view ?: return
            val place = view.layoutParams as LayoutParams
            val metrics = service.resources.displayMetrics
            place.x = (place.x + dx.roundToInt()).coerceIn(0, maxOf(0, metrics.widthPixels - view.width))
            place.y = (place.y + dy.roundToInt()).coerceIn(0, maxOf(0, metrics.heightPixels - view.height))
            manager.updateViewLayout(view, place)
        }
    }

    companion object {
        /** Whoever can be seen must know it: also in a large view without an overview, and until the recording has ended. */
        fun showsNote(pupil: PupilState?, recording: Boolean): Boolean = recording || pupil?.viewed == true || pupil?.sign != null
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
