package io.github.wi_wissen.goldfish

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.reset.NewDay
import io.github.wi_wissen.goldfish.store.LocalState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class NewDayTest {
    private val state = LocalState(ApplicationProvider.getApplicationContext<Context>())
    private var zone = ZoneId.of("Europe/Berlin")
    private var boot = 3
    private var elapsed = 60_000L
    private var clock = at("2027-01-11T08:00")
    private fun at(time: String) = LocalDateTime.parse(time).atZone(zone).toInstant().toEpochMilli()
    private fun newDay() = NewDay(state, { boot }, { clock }, { elapsed }, { zone })

    /** Time goes on. */
    private fun until(time: String) {
        elapsed += at(time) - clock
        clock = at(time)
    }

    @Test
    fun `a used tablet, the same and the next day`() {
        val day = newDay()
        day.begin(screenOn = true)
        until("2027-01-11T23:59")
        assertFalse(day.isDue())
        until("2027-01-12T00:01")
        assertTrue(day.isDue())
        assertTrue("until it was emptied", day.isDue())
        day.begin(screenOn = false)
        assertFalse(day.isDue())
    }

    @Test
    fun `an empty tablet is not emptied again`() {
        val day = newDay()
        day.begin(screenOn = false)
        until("2027-01-13T07:30")
        assertFalse("over the weekend", day.isDue())
        day.touched()
        until("2027-01-13T23:00")
        assertFalse("used since this morning", day.isDue())
        until("2027-01-14T07:00")
        assertTrue(day.isDue())
    }

    @Test
    fun `the clock was wrong and is corrected`() {
        val day = newDay()
        clock = at("2020-01-01T00:00")
        day.begin(screenOn = true)
        elapsed += 60_000
        clock = at("2027-01-11T08:01")
        assertFalse("begun a minute ago", day.isDue())
        until("2027-01-12T08:00")
        assertTrue(day.isDue())
        clock = at("2020-01-01T12:00") // wrong again: the day before has still ended
        assertTrue(day.isDue())
    }

    @Test
    fun `the app or the tablet starts again`() {
        newDay().begin(screenOn = false)
        until("2027-01-12T08:00")
        assertTrue("nobody knows whether it was used", newDay().isDue())
        boot = 4
        elapsed = 30_000
        assertFalse("a start empties anyway", newDay().isDue())
        until("2027-01-13T08:00")
        assertTrue("without a note it began with the start", newDay().isDue())
    }

    @Test
    fun `the alarm, also when the clocks change`() {
        fun next() = Instant.ofEpochMilli(newDay().next()).atZone(zone).toLocalDateTime().toString()
        clock = at("2027-03-28T01:00") // 23 hours
        assertEquals("2027-03-29T00:00:10", next())
        zone = ZoneId.of("America/Santiago")
        clock = at("2027-09-04T20:00") // there is no midnight
        assertEquals("2027-09-05T01:00:10", next())
    }
}
