package io.github.wi_wissen.goldfish.reset

import io.github.wi_wissen.goldfish.store.LocalState
import java.time.Instant
import java.time.ZoneId

/**
 * A new day is a new session, also on a tablet that was only laid aside. When the session began is kept as time since
 * the start of the tablet and counted back from the clock of today, because the clock may have been wrong then.
 */
class NewDay(
    private val state: LocalState,
    private val bootCount: () -> Int,
    private val clock: () -> Long,
    private val elapsed: () -> Long,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    /** Emptied, and the screen has been off since. After a crash of the app nobody knows. */
    @Volatile
    private var untouched = false
    val isUntouched: Boolean get() = untouched

    /** The tablet was emptied. */
    fun begin(screenOn: Boolean) {
        state.sessionBegan = bootCount() to elapsed()
        untouched = !screenOn
    }

    /** Somebody has the tablet now. */
    fun touched() {
        untouched = false
    }

    /** What is on the tablet belongs to an earlier day. An empty tablet just takes over the new day. */
    @Synchronized
    fun isDue(): Boolean {
        // Without a note the session began with the start of the tablet.
        val began = state.sessionBegan?.takeIf { it.first == bootCount() }?.second ?: 0L
        val now = clock()
        if (day(now - (elapsed() - began)) == day(now)) return false
        if (!untouched) return true
        begin(screenOn = false)
        return false
    }

    /** A little after the next midnight. */
    fun next(): Long = Instant.ofEpochMilli(clock()).atZone(zone()).toLocalDate().plusDays(1)
        .atStartOfDay(zone()).toInstant().toEpochMilli() + AFTER_MS

    private fun day(time: Long) = Instant.ofEpochMilli(time).atZone(zone()).toLocalDate()

    private companion object {
        const val AFTER_MS = 10_000L
    }
}
