package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.admin.SettingsGuard
import io.github.wi_wissen.goldfish.projector.OnePage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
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
    private val guard = SettingsGuard(device, { settings }, { true })
    private val watched = MutableStateFlow(true)
    private val projector = MutableStateFlow<String?>(null)
    private var started = 0
    private var homes = 0

    private fun TestScope.page() = OnePage(backgroundScope, guard, { settings }, watched, projector, { homes++ }) { currentTime }

    private fun OnePage.open() = open(settings, cast) { started++ }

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
        assertEquals(setOf(settings), device.suspended)
        assertFalse(guard.leadsAway || page.belongs(cast))
        assertFalse("only once", page.end())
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
        assertFalse(guard.onePage)
        assertEquals(setOf(settings), device.suspended)
    }

    @Test
    fun `closes after some minutes, and when nobody leads away any more`() = runTest {
        device.notSuspendable += settings
        guard.close()
        val page = page()
        page.open()
        advanceTimeBy(OnePage.MINUTES * 60_000L + 1)
        assertEquals(1, homes)
        assertTrue("as before", guard.leadsAway && !guard.onePage)
        page.open()
        runCurrent()
        watched.value = false
        runCurrent()
        assertEquals(2, homes)
        assertFalse(guard.onePage)
        started = 0
        assertTrue("without the service all of them are open on this version", page.mayOpen(settings) && page.open())
        assertEquals(1, started)
        assertFalse(guard.onePage)
        assertTrue("an app of its own is no matter of the settings", page.mayOpen("com.samsung.android.smartmirroring"))
    }

    @Test
    fun `without the service a suspended app stays closed`() = runTest {
        guard.close()
        watched.value = false
        val page = page()
        assertFalse(page.mayOpen(settings) || page.open())
        assertEquals(setOf(settings), device.suspended)
        assertEquals(0, started)
    }

    @Test
    fun `the start screen closes it, but not while it is only opening`() = runTest {
        guard.close()
        val page = page()
        page.open()
        page.onHome()
        assertTrue(guard.onePage)
        advanceTimeBy(4_000)
        page.onHome()
        assertFalse(guard.onePage)
        advanceTimeBy(OnePage.MINUTES * 60_000L)
        assertEquals("nobody is taken out of what they do next", 0, homes)
    }

    @Test
    fun `where the settings are open, nothing closes them`() = runTest {
        watched.value = false
        val page = page()
        guard.open()
        assertTrue(page.open())
        assertFalse(guard.onePage || guard.isClosed)
        guard.close()
        watched.value = true
        page.open()
        guard.open() // an admin
        assertFalse(page.end())
        assertFalse(guard.isClosed)
    }

    @Test
    fun `a page that does not start leaves nothing open`() = runTest {
        guard.close()
        val page = page()
        assertTrue(runCatching { page.open(settings, cast) { throw SecurityException() } }.isFailure)
        assertFalse(guard.onePage)
        assertEquals(setOf(settings), device.suspended)
    }
}
