package io.github.wi_wissen.goldfish.classroom

import android.content.Context
import android.os.PowerManager
import android.view.Display
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.capture.ScreenCapture
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

/** Delivers the pictures a teacher wants to see, and only as long as somebody wants them. */
@OptIn(ExperimentalCoroutinesApi::class)
class ScreenFeed(private val context: Context, private val capture: ScreenCapture, private val pupil: PupilService) {
    suspend fun run(demand: CaptureDemand) {
        if (demand == CaptureDemand.NONE) {
            // Teachers change the size of their window more often than Android should start a recording.
            delay(LINGER_MS)
            capture.release(pupil)
            return
        }
        // The accessibility service shows the note "Fernansicht aktiv". Without it nobody looks at this screen.
        GuppyAccessibilityService.instance.map { it != null }.distinctUntilChanged().collectLatest { canTell ->
            if (canTell) {
                record(demand)
            } else {
                capture.release(pupil)
                pupil.setPicture(PictureState.NONE)
            }
        }
    }

    private suspend fun record(demand: CaptureDemand) {
        val interval = if (demand == CaptureDemand.FULL) FULL_MS else OVERVIEW_MS
        if (!isScreenOn()) pupil.setPicture(PictureState.OFF)
        capture.use(pupil, interval, pupil::offerFrame)
        try {
            while (true) {
                val monitor = monitorInUse()
                if (monitor != null) {
                    monitorPictures(monitor, interval)
                } else if (capture.start()) {
                    onTablet()
                    capture.repeat(pupil) // the screen may not change for a long time
                    waitForStop()
                } else {
                    onTablet()
                    singlePictures(interval)
                }
            }
        } finally {
            capture.use(pupil, interval, null) // the next demand usually follows at once
        }
    }

    /** Until the recording ends or somebody goes on working at the monitor. */
    private suspend fun waitForStop() {
        while (capture.isRunning) {
            if (monitorInUse() != null) return
            withTimeoutOrNull(LOOK_MS) { capture.awaitStop() }
            capture.catchUp(pupil)
        }
        delay(RESTART_MS)
    }

    private fun onTablet() {
        GuppyAccessibilityService.instance.value?.injector?.display = Display.DEFAULT_DISPLAY
    }

    private fun monitorInUse(): Int? =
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
            capture.use(pupil, interval, pupil::offerFrame)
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
        const val RETRY_MS = 60_000L
        const val LINGER_MS = 5_000L
    }
}
