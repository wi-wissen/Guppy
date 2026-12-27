package io.github.wi_wissen.goldfish.kiosk

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.capture.Questions
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

/**
 * The last safety net of the start screen, with the windows as Android reports them: neither the start screen of the
 * manufacturer nor, while a lock page or a cover is up, anything else stays in front. How it got there does not matter.
 *
 * The manufacturer's start screen is neither hidden nor suspended, because the list of recent apps and the gestures of
 * Android belong to it.
 */
class HomeGuard(private val service: AccessibilityService, private val graph: AppGraph) {
    private val looks = Channel<Unit>(Channel.CONFLATED)
    private val others by lazy { graph.catalog.otherHomes() }

    /** Only the names of the app and of its page are looked at. The list of recent apps is a page of its own and stays. */
    fun onEvent(event: AccessibilityEvent) {
        val opened = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            others.any { it.packageName == event.packageName && it.className == event.className }
        if (opened || graph.kiosk.screen.value.shut) looks.trySend(Unit)
    }

    /** Until the service ends. It begins with a look, because after a crash nobody reports what is in front already. */
    suspend fun run() {
        delay(START_MS) // Android opens the start screen itself, usually
        look()
        for (request in looks) look()
    }

    private suspend fun look() {
        repeat(TRIES) {
            if (!graph.state.finished || !graph.control.isDeviceOwner) return
            val app = Questions.ask { inFront() }
            val shut = graph.kiosk.screen.value.shut
            val wrong = if (shut) app != service.packageName else others.any { it.packageName == app }
            if (app != null) {
                if (!wrong) return
                Log.i("Guppy", if (shut) "something was in front of the page that holds" else "another start screen was in front")
                graph.focusHome()
            }
            delay(AGAIN_MS)
        }
    }

    /** The app whose page is in use on the tablet's own screen. Keyboards, notices and Android's bars are no pages. */
    private fun inFront(): String? = service.windowsOnAllDisplays[Display.DEFAULT_DISPLAY].orEmpty()
        .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        .let { pages -> pages.find { it.isActive } ?: pages.maxByOrNull { it.layer } }?.root?.packageName?.toString()

    private companion object {
        const val START_MS = 2_000L
        const val AGAIN_MS = 1_000L
        const val TRIES = 10
    }
}
