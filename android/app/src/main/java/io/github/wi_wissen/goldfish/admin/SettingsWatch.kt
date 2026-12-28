package io.github.wi_wissen.goldfish.admin

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.delay

/**
 * Android 15 and newer refuse to suspend the settings. Where the accessibility service is off, this looks which page is in
 * front, and puts the start screen above a page of the settings.
 *
 * It reads nothing but the name of the page in front, only while the screen is on in a pupil's session, compares it with
 * the list of settings pages, keeps nothing, writes nothing to a file or the log and sends nothing. Neither a teacher nor a
 * server gets to know it.
 */
class SettingsWatch(
    /** The page that came to the front last since the given time, null: none has. */
    private val newest: (since: Long) -> Page?,
    private val isSetting: (app: String, page: String) -> Boolean,
    private val isScreenOn: () -> Boolean,
    private val sendAway: () -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    class Page(val app: String, val name: String, val at: Long)

    /** Looks until it is cancelled. */
    suspend fun run() {
        var since = now() - BEFORE_MS // it may have been opened a moment ago
        var isOpen = false
        var sent = 0L
        while (true) {
            if (!isScreenOn()) {
                delay(DARK_MS)
                continue
            }
            // The clock was set back: a page that opens now is older than the last one, and nobody would see it.
            if (since > now() + AHEAD_MS) since = now() - BEFORE_MS
            newest(since)?.let {
                since = it.at + 1
                isOpen = isSetting(it.app, it.name)
                sent = 0
            }
            // Again and again until something else is in front: a start gets lost now and then.
            if (isOpen && now() - sent !in 0 until AGAIN_MS) {
                sent = now()
                sendAway()
            }
            delay(LOOK_MS)
        }
    }

    companion object {
        /** Measured: at 100 ms one of twenty very fast fingers changes something, at 300 ms five. */
        const val LOOK_MS = 100L
        private const val DARK_MS = 1_000L
        private const val AGAIN_MS = 700L
        private const val BEFORE_MS = 5_000L

        /** Android's times of the pages may be ahead of the clock by so much. */
        private const val AHEAD_MS = 1_000L

        fun isNeeded(version: Int = Build.VERSION.SDK_INT) = version >= Build.VERSION_CODES.VANILLA_ICE_CREAM

        fun of(context: Context, isSetting: (String, String) -> Boolean, sendAway: () -> Unit): SettingsWatch {
            val usage = context.getSystemService(UsageStatsManager::class.java)
            val event = UsageEvents.Event()
            return SettingsWatch(
                newest = { since ->
                    var page: Page? = null
                    val events = usage.queryEvents(since, System.currentTimeMillis() + AHEAD_MS)
                    while (events?.getNextEvent(event) == true) {
                        if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) page = Page(event.packageName.orEmpty(), event.className.orEmpty(), event.timeStamp)
                    }
                    page
                },
                isSetting = isSetting,
                isScreenOn = context.getSystemService(PowerManager::class.java)::isInteractive,
                sendAway = sendAway,
            )
        }
    }
}
