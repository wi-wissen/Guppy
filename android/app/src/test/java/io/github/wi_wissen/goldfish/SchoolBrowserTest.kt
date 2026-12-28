package io.github.wi_wissen.goldfish

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.admin.AppSettings.Companion.BRAVE
import io.github.wi_wissen.goldfish.admin.AppSettings.Companion.CHROME
import io.github.wi_wissen.goldfish.admin.SchoolBrowser
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SchoolBrowserTest {
    private val state = LocalState(ApplicationProvider.getApplicationContext<Context>())
    private val device = FakeDevice().apply {
        browsers += listOf(CHROME, MAKER)
        installed = mutableSetOf(CHROME, MAKER)
        browser = CHROME
    }
    private var rules = SchoolBrowser.Rules(true, listOf("org.example.app", BRAVE))
    private var mayHide = true
    private fun browser() = SchoolBrowser(
        device, state, { rules }, { it in device.installed && it !in device.hidden }, { device.browsers - device.hidden }, { mayHide },
    )

    private fun install(name: String) {
        device.installed += name
        device.browsers += name
    }

    @Test
    fun `only the browser of the school is left on a pupil tablet`() = runTest {
        browser().apply()
        assertTrue("nothing hides before it is there", device.hidden.isEmpty())
        install(BRAVE)
        browser().apply()
        assertEquals(setOf(CHROME, MAKER), device.hidden)
        assertEquals(BRAVE, device.browser)
        assertEquals("nothing of a pupil waits in them", listOf(CHROME, MAKER), device.cleared)

        device.installed -= BRAVE
        browser().apply()
        assertTrue("gone again: the tablet keeps a browser", device.hidden.isEmpty())
        device.installed += BRAVE
        browser().apply()
        rules = SchoolBrowser.Rules(false, rules.listed)
        browser().apply()
        assertTrue("a teacher chooses", device.hidden.isEmpty() && state.hiddenApps.isEmpty())
    }

    @Test
    fun `another listed browser hides only until Android has chosen`() = runTest {
        install(BRAVE)
        rules = SchoolBrowser.Rules(true, listOf(BRAVE), kept = listOf(CHROME))
        browser().apply()
        assertEquals(BRAVE, device.browser)
        assertEquals(setOf(MAKER), device.hidden)
        assertEquals(setOf(MAKER), state.hiddenApps)

        // The app ended while it was hidden.
        device.hidden += CHROME
        state.hiddenApps += CHROME
        browser().showListed()
        assertEquals(setOf(MAKER), device.hidden)
        browser().showAll()
        assertTrue(device.hidden.isEmpty() && state.hiddenApps.isEmpty())
    }

    @Test
    fun `a browser in use stays until the next reset`() = runTest {
        mayHide = false // somebody has Chrome in front
        install(BRAVE)
        browser().apply()
        assertTrue("neither gone nor emptied", device.hidden.isEmpty() && device.cleared.isEmpty() && state.hiddenApps.isEmpty())
        assertEquals("nor does it hide for a moment", CHROME, device.browser)
        browser().apply(covered = true)
        assertEquals(setOf(CHROME, MAKER), device.hidden)
        assertEquals(listOf(CHROME, MAKER), device.cleared)
        assertEquals(BRAVE, device.browser)

        rules = SchoolBrowser.Rules(true, listOf(BRAVE), kept = listOf(CHROME))
        browser().apply()
        assertEquals("what is wanted again comes back at once", setOf(MAKER), device.hidden)
    }

    @Test
    fun `a browser that Android needs itself stays`() = runTest {
        install(BRAVE)
        device.needed += MAKER
        browser().apply(covered = true)
        assertEquals(setOf(CHROME), device.hidden)
        assertEquals(listOf(CHROME), device.cleared)
    }

    @Test
    fun `nothing hides during a reset`() = runTest {
        install(BRAVE)
        mayHide = false
        browser().apply()
        assertTrue(device.hidden.isEmpty() && state.hiddenApps.isEmpty())
    }

    private companion object {
        const val MAKER = "com.example.maker.browser"
    }
}
