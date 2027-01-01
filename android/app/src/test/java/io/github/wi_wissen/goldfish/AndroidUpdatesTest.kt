package io.github.wi_wissen.goldfish

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.apps.Downloads
import io.github.wi_wissen.goldfish.config.UpdateProgress
import io.github.wi_wissen.goldfish.store.LocalState
import io.github.wi_wissen.goldfish.updates.AndroidUpdates
import io.github.wi_wissen.goldfish.updates.SupportDates
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class AndroidUpdatesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val state = LocalState(context)
    private val control = FakeDevice()
    private val zone = ZoneId.of("Europe/Berlin")
    private var boot = 3
    private var elapsed = 1_000L
    private var clock = at("2027-01-13T20:00") // a Wednesday
    private val later = mutableListOf<Pair<Long, () -> Unit>>()
    private fun at(time: String): Instant = LocalDateTime.parse(time).atZone(zone).toInstant()
    private fun updates() = AndroidUpdates(control, state, { boot }, { elapsed }, { clock }, { zone }) { ms, action -> later += elapsed + ms to action }
    private val rules get() = control.calls.filter { it.startsWith("updates ") }

    private fun pass(ms: Long) {
        elapsed += ms
        clock = clock.plusMillis(ms)
        later.filter { it.first <= elapsed }.also(later::removeAll).forEach { it.second() }
    }

    @Test
    fun `every tablet installs at night, without any setting`() {
        val updates = updates()
        updates.apply()
        assertEquals(listOf("updates false"), rules)
        assertEquals(UpdateProgress.CURRENT, updates.update.value.progress)
    }

    @Test
    fun `asked for by a person it is installed at once, until the restart`() {
        val updates = updates()
        updates.apply()
        assertFalse("nothing is waiting", updates.installNow(byPerson = true))
        assertEquals(listOf("updates false"), rules)
        control.waitingUpdate = at("2027-01-12T09:00").toEpochMilli()
        assertTrue(updates.installNow(byPerson = true))
        assertEquals("updates true", rules.last())
        assertEquals(UpdateProgress.INSTALLING, updates.update.value.progress)
        updates.touched()
        updates.apply() // settings of the school, or this app has died
        assertEquals("updates true", rules.last())
        boot++
        elapsed = 1_000
        control.waitingUpdate = null
        updates().run {
            apply()
            assertEquals("updates false", rules.last())
            assertEquals(UpdateProgress.CURRENT, update.value.progress)
        }
    }

    @Test
    fun `what comes to nothing does not surprise a later lesson`() {
        control.waitingUpdate = at("2027-01-12T09:00").toEpochMilli()
        val updates = updates()
        updates.installNow(byPerson = true)
        pass(2 * 3_600_000L)
        assertEquals("updates true", rules.last())
        pass(3_700_000L)
        assertEquals("updates false", rules.last())
        assertEquals(UpdateProgress.WAITING, updates.update.value.progress)
    }

    @Test
    fun `a tablet that is off at night catches up when nobody uses it`() {
        control.waitingUpdate = at("2027-01-10T10:00").toEpochMilli()
        val updates = updates()
        updates.catchUp(used = true, battery = 90)
        updates.catchUp(used = false, battery = 30)
        assertEquals(emptyList<String>(), rules)
        updates.catchUp(used = false, battery = 60)
        assertEquals(listOf("updates true"), rules)
        updates.touched()
        assertEquals("somebody takes it before it has begun", "updates false", rules.last())
    }

    @Test
    fun `when it is due`() {
        fun due(since: String, now: String) = AndroidUpdates.isDue(at(since), at(now).atZone(zone))
        assertFalse("the nights come first", due("2027-01-11T10:00", "2027-01-13T20:00"))
        assertTrue(due("2027-01-10T10:00", "2027-01-13T20:00"))
        assertFalse("a lesson", due("2027-01-10T10:00", "2027-01-14T10:00"))
        assertFalse(due("2027-01-05T10:00", "2027-01-14T07:00"))
        assertTrue(due("2027-01-05T10:00", "2027-01-14T06:59"))
        assertTrue(due("2027-01-05T10:00", "2027-01-14T17:00"))
        assertTrue("a Saturday", due("2027-01-10T10:00", "2027-01-16T10:00"))
        assertTrue("before Android asks", due("2026-12-30T09:00", "2027-01-13T10:00"))
        assertFalse("the clock was wrong", due("2030-01-01T00:00", "2027-01-13T20:00"))
    }

    private class Web(var answer: String?) : Downloads {
        val asked = mutableListOf<String>()
        override suspend fun text(url: String): String {
            asked += url
            return answer ?: throw IOException("away")
        }
        override suspend fun file(url: String, target: File, etag: String?): String? = error("not needed")
        override suspend fun range(url: String, from: Long?, count: Int): Downloads.Part? = null
        override suspend fun redirect(url: String): String? = null
    }

    @Test
    fun `the dates Android versions end`() = runTest {
        val builtIn = context.assets.open("android-support.json").use { it.readBytes().decodeToString() }
        val stored = File(context.cacheDir, "support.json").apply { delete() }
        val web = Web(null)
        fun dates() = SupportDates({ builtIn }, stored, web, "https://example.org/app")
        val first = dates()
        assertEquals(LocalDate.parse("2026-02-02"), first.endOf(33))
        assertNull(first.endOf(36))
        assertNull("a version nobody knows", first.endOf(99))
        first.refresh()
        assertEquals("without an answer it stays", LocalDate.parse("2026-02-02"), first.endOf(33))
        web.answer = "<html>"
        first.refresh()
        assertEquals(LocalDate.parse("2026-02-02"), first.endOf(33))
        web.answer = """{"ends": {"33": "2026-02-02", "34": "2027-03-01", "35": "soon", "x": "2027-01-01"}}"""
        first.refresh()
        assertEquals(LocalDate.parse("2027-03-01"), first.endOf(34))
        assertNull(first.endOf(35))
        assertEquals("also after a restart without a network", LocalDate.parse("2027-03-01"), dates().endOf(34))
        assertEquals(setOf("https://example.org/app/android-support.json"), web.asked.toSet())
        web.asked.clear()
        SupportDates({ builtIn }, stored, web, "").refresh()
        assertEquals("a preview has no address", emptyList<String>(), web.asked)
    }
}
