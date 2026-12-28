package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.admin.SettingsGuard
import io.github.wi_wissen.goldfish.projector.OnePage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class OnePageTest {
    private val settings = "com.android.settings"
    private val cast = "$settings.Settings\$WifiDisplaySettingsActivity"
    private val home = "$settings.homepage.SettingsHomepageActivity"
    private val device = FakeDevice()
    private val guard = settingsGuard(device, settings)
    private val projector = MutableStateFlow<String?>(null)
    private var teacher = true
    private var started = 0
    private var homes = 0
    private val memory = object : OnePage.Memory {
        override var isOpen = false
        var wake: Long? = null
        override fun wakeIn(ms: Long?) { wake = ms }
    }

    private fun TestScope.page() = OnePage(backgroundScope, guard, { settings }, { teacher }, projector, { homes++ }, memory) { currentTime }

    private fun OnePage.open() = open(settings, cast) { started++ }

    private fun assertClosed() {
        assertEquals(setOf(settings), device.suspended)
        assertFalse(guard.onePage || memory.isOpen)
        assertEquals(null, memory.wake)
    }

    @Test
    fun `only this page opens, and every other one still leads back`() = runTest {
        guard.close()
        val page = page()
        assertTrue(page.open())
        assertEquals(1, started)
        assertTrue("Android would refuse it", device.suspended.isEmpty())
        assertEquals("the rules hold", SettingsGuard.rules().toSet(), device.restrictions)
        assertTrue("for everything else", guard.isClosed && guard.leadsAway)
        assertTrue(page.belongs(cast))
        assertTrue("its questions", page.belongs("android.app.AlertDialog"))
        listOf("$settings.SubSettings", "$settings.Settings\$WifiSettingsActivity", "com.oem.settings.Other").forEach { assertFalse(it, page.belongs(it)) }
        assertTrue("on a large screen Android goes by way of it", page.belongs(home))
        advanceTimeBy(5_000)
        assertFalse("later it is a person who goes up", page.belongs(home))
        assertTrue(page.end())
        assertClosed()
        assertFalse(guard.leadsAway || page.belongs(cast))
        assertFalse("only once", page.end())
    }

    @Test
    fun `never for a pupil or for nobody, on no version`() = runTest {
        teacher = false
        for (refuses in listOf(false, true)) {
            if (refuses) device.notSuspendable += settings
            guard.open()
            guard.close()
            val page = page()
            assertFalse(page.mayOpen(settings) || page.open())
            assertFalse(guard.onePage || memory.isOpen)
            assertTrue(guard.isClosed)
        }
        assertEquals(0, started)
        assertTrue("an app of its own is no matter of the settings", page().mayOpen("com.samsung.android.smartmirroring"))
    }

    @Test
    fun `a sign-out in the moment of opening leaves nothing open`() = runTest {
        guard.close()
        assertFalse(page().open(settings, cast) { teacher = false })
        assertClosed()
    }

    @Test
    fun `closes when the picture is there`() = runTest {
        guard.close()
        page().open()
        advanceTimeBy(20_000)
        assertEquals(0, homes)
        projector.value = "Epson"
        advanceTimeBy(2_000)
        assertEquals(1, homes)
        assertClosed()
    }

    @Test
    fun `closes after some minutes, as it was before`() = runTest {
        device.notSuspendable += settings
        guard.close()
        page().open()
        advanceTimeBy(OnePage.MINUTES * 60_000L + 1)
        assertEquals(1, homes)
        assertTrue(guard.leadsAway && !guard.onePage)
    }

    @Test
    fun `the start screen closes it, but not while it is only opening`() = runTest {
        guard.close()
        val page = page()
        page.open()
        val passing = launch { page.onHome() } // the start screen for a moment
        advanceTimeBy(1_000)
        passing.cancel()
        advanceTimeBy(4_000)
        assertTrue(guard.onePage)
        page.onHome()
        assertClosed()
        page.open()
        page.onHome() // it stays: somebody has pressed home at once
        assertClosed()
        advanceTimeBy(OnePage.MINUTES * 60_000L)
        assertEquals("nobody is taken out of what they do next", 0, homes)
    }

    @Test
    fun `without the service, the look at the page in front goes on while the page is open`() = runTest {
        guard.close()
        assertFalse("suspended", guard.isLeading.value)
        val page = page()
        page.open()
        assertTrue(guard.isLeading.value)
        page.end()
        assertFalse(guard.isLeading.value)
    }

    @Test
    fun `after a crash the page is led away from, whoever is first to notice`() = runTest {
        guard.close()
        page().open()
        val again = settingsGuard(device, settings) // the app starts anew and knows only what it has written down
        val page = OnePage(backgroundScope, again, { settings }, { false }, projector, { homes++ }, memory) { currentTime }
        page.leave() // nobody is a teacher
        assertEquals(1, homes)
        again.close()
        page.leave()
        assertEquals("nobody is taken out of what they do next", 1, homes)
        assertFalse(again.onePage || memory.isOpen)
        assertEquals(setOf(settings), device.suspended)
    }

    @Test
    fun `an alarm brings the app back if it dies meanwhile, and its start closes the page`() = runTest {
        guard.close()
        page().open()
        assertEquals(OnePage.WAKE_MS, memory.wake)
        memory.wake = 1
        advanceTimeBy(OnePage.WAKE_MS / 2 + 1)
        assertEquals("put off while the app lives", OnePage.WAKE_MS, memory.wake)
        val restarted = settingsGuard(device, settings)
        restarted.close()
        val page = OnePage(backgroundScope, restarted, { settings }, { false }, projector, { homes++ }, memory) { currentTime }
        page.leave()
        assertEquals("the page may still be in front", 1, homes)
        assertEquals(setOf(settings), device.suspended)
        assertFalse(memory.isOpen)
        page.leave()
        assertEquals(1, homes)
    }

    @Test
    fun `where the settings are open, nothing closes them`() = runTest {
        teacher = false // a teacher's tablet without a screen lock
        val page = page()
        guard.open()
        assertTrue(page.open())
        assertFalse(guard.onePage || guard.isClosed || memory.isOpen)
        teacher = true
        guard.close()
        page.open()
        guard.open() // an admin
        assertFalse(page.end())
        assertFalse(guard.isClosed || memory.isOpen)
    }

    @Test
    fun `a page that does not start leaves nothing open`() = runTest {
        guard.close()
        assertTrue(runCatching { page().open(settings, cast) { throw SecurityException() } }.isFailure)
        assertClosed()
    }
}
