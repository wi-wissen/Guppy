package io.github.wi_wissen.goldfish.classroom

import android.content.Context
import android.os.PowerManager
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.capture.ScreenCapture
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Delivers the pictures a teacher wants to see, and only as long as somebody wants them. */
@OptIn(ExperimentalCoroutinesApi::class)
class ScreenFeed(private val context: Context, private val capture: ScreenCapture, private val pupil: PupilService) {
    suspend fun run(demand: CaptureDemand) {
        if (demand == CaptureDemand.NONE) {
            // Teachers change the size of their window more often than Android should start a recording.
            delay(LINGER_MS)
            capture.stop()
            return
        }
        // The accessibility service shows the note "Fernansicht aktiv". Without it nobody looks at this screen.
        GuppyAccessibilityService.instance.map { it != null }.distinctUntilChanged().collectLatest { canTell ->
            if (canTell) {
                record(demand)
            } else {
                capture.stop()
                pupil.setPicture(PictureState.NONE)
            }
        }
    }

    private suspend fun record(demand: CaptureDemand) {
        val interval = if (demand == CaptureDemand.FULL) FULL_MS else OVERVIEW_MS
        if (!isScreenOn()) pupil.setPicture(PictureState.OFF)
        capture.minimumMs = interval
        capture.consumer = pupil::offerFrame
        try {
            while (true) {
                if (capture.start()) {
                    capture.repeat() // the screen may not change for a long time
                    waitForStop()
                } else {
                    singlePictures(interval)
                }
            }
        } finally {
            capture.consumer = null
        }
    }

    private suspend fun waitForStop() {
        capture.awaitStop()
        delay(RESTART_MS)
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
        const val RESTART_MS = 1_000L
        const val RETRY_MS = 60_000L
        const val LINGER_MS = 5_000L
    }
}
