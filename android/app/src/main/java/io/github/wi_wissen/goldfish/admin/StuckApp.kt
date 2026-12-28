package io.github.wi_wissen.goldfish.admin

import android.os.SystemClock

/**
 * A page of Android's settings that an app opens lies in the window of that app and stays there when Guppy leads away from
 * it (Android 15 and newer). Whenever the app is opened again, that page comes with it, and Guppy leads away once more:
 * nobody would get into the app any more, not even after a reset. So the app is then started anew, without what lay in its
 * window.
 */
class StuckApp(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private var app: String? = null
    private var at = 0L
    private var startedAnew: Long? = null

    /** From the start screen, by a notification, by a kiosk with one app, or after a lock. */
    @Synchronized
    fun onOpened(app: String) {
        this.app = app
        at = now()
    }

    /** Guppy has led away from the settings. The app to start anew, null: they did not come with one. Only once for each opening. */
    @Synchronized
    fun onLedAway(): String? = app.takeIf { now() - at <= SOON_MS }.also {
        app = null
        if (it != null) startedAnew = now() // from here on, not only from its start: the old page may speak up in between
    }

    /** The app starts anew now. The old page may still come up for a moment before Android throws it away. */
    @Synchronized
    fun onStartedAnew() {
        startedAnew = now()
    }

    /** Whoever leads away now would lead away from the app that has just started. Afterwards one has to look again. */
    val isStartingAnew: Boolean @Synchronized get() = startedAnew?.let { now() - it < CLOSING_MS } == true

    companion object {
        const val CLOSING_MS = 1_500L

        /** So long an app may take to show what lies in its window, on a slow tablet too. Nobody has done much in it by then. */
        const val SOON_MS = 10_000L
    }
}
