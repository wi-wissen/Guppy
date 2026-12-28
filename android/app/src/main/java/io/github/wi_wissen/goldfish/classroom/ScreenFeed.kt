package io.github.wi_wissen.goldfish.classroom

import android.content.Context
import android.os.PowerManager
import android.view.Display
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.capture.ScreenCapture
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Delivers the pictures a teacher wants to see, and only as long as somebody wants them. None leaves the tablet while
 * "Fernansicht aktiv" is not to be seen on it: a sentence takes its place then.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScreenFeed(
    private val context: Context,
    private val capture: ScreenCapture,
    private val pupil: PupilService,
    private val overlay: StateFlow<ClassroomOverlay?>,
) {
    suspend fun run(demand: CaptureDemand) {
        if (demand == CaptureDemand.NONE) {
            // Teachers change the size of their window more often than Android should start a recording.
            delay(LINGER_MS)
            capture.release(pupil)
            return
        }
        overlay.map { it != null }.distinctUntilChanged().collectLatest { canTell ->
            if (canTell) {
                coroutineScope {
                    val aside = launch { explainPauses() }
                    // A picture may have come before the note was drawn, and a still screen sends no new one.
                    val note = launch { overlay.flatMapLatest { it?.note ?: flowOf(null) }.collect { if (it != null) capture.repeat(pupil) } }
                    try {
                        record(demand)
                    } finally {
                        aside.cancel()
                        note.cancel()
                    }
                }
            } else {
                capture.release(pupil)
                pupil.setPicture(PictureState.NONE)
            }
        }
    }

    private class Size(val width: Int, val height: Int)

    /** The size of the first picture without the note, null while the note is to be seen. */
    private val withheld = MutableStateFlow<Size?>(null)

    @Volatile
    private var size = Size(1280, 800)

    /** On the thread of the recording. */
    private fun offer(frame: Frame) {
        size = Size(frame.width, frame.height)
        synchronized(withheld) {
            if (overlay.value?.showsNoteIn(frame) == true) {
                withheld.value = null
                pupil.offerFrame(frame)
            } else if (withheld.value == null) {
                withheld.value = size
            }
        }
    }

    /** Not at once: the note itself needs a moment when somebody begins to watch. */
    private suspend fun explainPauses() {
        withheld.collectLatest { now ->
            if (now == null) return@collectLatest
            delay(PATIENCE_MS)
            val picture = TextPicture.draw(context.getString(R.string.view_paused), now.width, now.height)
            synchronized(withheld) { if (withheld.value === now) pupil.offerFrame(picture) }
        }
    }

    private suspend fun record(demand: CaptureDemand) {
        val interval = if (demand == CaptureDemand.FULL) FULL_MS else OVERVIEW_MS
        capture.use(pupil, interval, ::offer)
        try {
            while (true) {
                val monitor = monitorInUse()
                if (monitor != null) {
                    monitorPictures(monitor, interval)
                } else if (capture.start()) {
                    onTablet()
                    capture.repeat(pupil) // the screen may not change for a long time
                    if (waitForStop()) pupil.offerFrame(size.let { TextPicture.draw(context.getString(R.string.view_ended), it.width, it.height) })
                    if (!capture.isRunning) delay(RESTART_MS)
                } else {
                    onTablet()
                    singlePictures(interval)
                }
            }
        } finally {
            capture.use(pupil, interval, null) // the next demand usually follows at once
        }
    }

    /**
     * Until the recording ends or somebody goes on working at the monitor. True: it ended although a teacher watches.
     * Newer versions of Android offer that to whoever touches their sign for the recording.
     */
    private suspend fun waitForStop(): Boolean {
        while (capture.isRunning) {
            if (monitorInUse() != null) return false
            withTimeoutOrNull(LOOK_MS) { capture.awaitStop() }
        }
        return true
    }

    private fun onTablet() {
        GuppyAccessibilityService.instance.value?.injector?.display = Display.DEFAULT_DISPLAY
    }

    private suspend fun monitorInUse(): Int? =
        GuppyAccessibilityService.instance.value?.displayInUse()?.takeIf { it != Display.DEFAULT_DISPLAY }

    /** Android records only its own screen without a question, so a monitor comes as single pictures. */
    private suspend fun monitorPictures(monitor: Int, interval: Long) {
        capture.use(pupil, interval, null)
        try {
            while (monitorInUse() == monitor) {
                val service = GuppyAccessibilityService.instance.value ?: return
                service.injector.display = monitor
                service.takePicture(monitor)?.let(pupil::offerFrame)
                delay(maxOf(interval, SCREENSHOT_MS))
            }
        } finally {
            capture.use(pupil, interval, ::offer)
        }
    }

    /** Without the recording the accessibility service takes pictures, at most one a second. */
    private suspend fun singlePictures(interval: Long) {
        val until = System.nanoTime() + RETRY_MS * 1_000_000
        while (System.nanoTime() < until) {
            val service = GuppyAccessibilityService.instance.value
            if (service == null) {
                pupil.setPicture(PictureState.NONE)
            } else if (isScreenOn()) {
                service.takePicture()?.let(pupil::offerFrame)
            }
            delay(maxOf(interval, SCREENSHOT_MS))
        }
    }

    private fun isScreenOn() = context.getSystemService(PowerManager::class.java).isInteractive

    private companion object {
        const val FULL_MS = 200L
        const val OVERVIEW_MS = 1_000L
        const val SCREENSHOT_MS = 1_100L // Android refuses more than one a second
        const val LOOK_MS = 1_500L
        const val RESTART_MS = 1_000L
        const val RETRY_MS = 20_000L
        const val LINGER_MS = 5_000L
        const val PATIENCE_MS = 700L
    }
}
