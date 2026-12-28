package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.admin.SettingsWatch
import io.github.wi_wissen.goldfish.admin.SettingsWatch.Page
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier

/** The page in front, where nothing else closes Android's settings. */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsWatchTest {
    private val pages = mutableListOf<Page>()
    private var looks = 0
    private var away = 0
    private var isScreenOn = true
    private val settings = "com.android.settings"

    private var clock = 0L // how far the clock was set

    private fun TestScope.time() = testScheduler.currentTime + clock

    private fun TestScope.opens(app: String) = pages.add(Page(app, "Page", time()))

    private fun TestScope.watch() = backgroundScope.launch {
        SettingsWatch(
            { since -> looks++; pages.lastOrNull { it.at >= since } }, { app, _ -> app == settings }, { isScreenOn }, { away++ }, { time() },
        ).run()
    }

    @Test
    fun `a page of the settings goes at once, any other stays`() = runTest {
        watch()
        opens("org.example.app")
        advanceTimeBy(5_000)
        assertEquals(0, away)
        opens(settings)
        advanceTimeBy(SettingsWatch.LOOK_MS + 1)
        assertEquals(1, away)
        opens("io.github.wi_wissen.goldfish")
        advanceTimeBy(5_000)
        assertEquals("gone, so nothing more happens", 1, away)
        opens(settings)
        advanceTimeBy(SettingsWatch.LOOK_MS + 1)
        assertEquals("the next one", 2, away)
    }

    @Test
    fun `it tries again until something else is in front`() = runTest {
        watch()
        opens(settings)
        advanceTimeBy(3_000)
        assertTrue("$away", away in 4..5)
        opens("io.github.wi_wissen.goldfish")
        advanceTimeBy(200)
        val before = away
        advanceTimeBy(3_000)
        assertEquals(before, away)
    }

    @Test
    fun `it finds one that was opened just before it began`() = runTest {
        opens(settings)
        advanceTimeBy(1_000)
        watch()
        advanceTimeBy(1)
        assertEquals(1, away)
    }

    @Test
    fun `a clock that is set back hides no page`() = runTest {
        clock = 100_000
        watch()
        opens("org.example.app")
        advanceTimeBy(1_000)
        clock -= 60_000
        opens(settings)
        advanceTimeBy(SettingsWatch.LOOK_MS + 1)
        assertEquals(1, away)
        clock -= 5_000
        advanceTimeBy(SettingsWatch.LOOK_MS + 1)
        assertEquals("and it is tried again without waiting for the old time", 2, away)
    }

    @Test
    fun `with a dark screen it does not look`() = runTest {
        isScreenOn = false
        watch()
        advanceTimeBy(60_000)
        assertEquals(0, looks)
        isScreenOn = true
        opens(settings)
        advanceTimeBy(1_200)
        assertTrue(away >= 1)
    }

    @Test
    fun `only from Android 15 on`() {
        assertFalse(SettingsWatch.isNeeded(34))
        assertTrue(SettingsWatch.isNeeded(35))
    }

    /** What docs/RIGHTS.md promises. */
    @Test
    fun `nothing is kept, written down or sent`() {
        val code = File("src/main/java/io/github/wi_wissen/goldfish/admin/SettingsWatch.kt").readText()
        for (word in listOf("Log", "println", "File", "prefs", "SharedPreferences", "LocalState", "openFileOutput", "contentResolver", "Socket", "Http", "graph", "StateFlow", "SharedFlow", "mutableList", "mutableMap")) {
            assertFalse(word, Regex("\\b$word").containsMatchIn(code))
        }
        val kept = SettingsWatch::class.java.declaredFields.filter { !Modifier.isStatic(it.modifiers) }
        assertTrue("only what it was given: ${kept.map { it.name }}", kept.all { Modifier.isFinal(it.modifiers) && Function::class.java.isAssignableFrom(it.type) })
        val users = File("src/main/java").walk().filter { it.extension == "kt" && "UsageStatsManager" in it.readText() }.map { it.name }.toList()
        assertEquals("one place reads it", listOf("SettingsWatch.kt"), users)
    }
}
