package io.github.wi_wissen.goldfish

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.admin.SchoolHome
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.store.LocalState
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SchoolHomeTest {
    private val state = LocalState(ApplicationProvider.getApplicationContext<Context>())
    private val device = FakeDevice()
    private var offered = listOf("a.dock", "a.folder", "a.game", "a.chat", "a.browser")
    private var layout: HomeLayout? = HomeLayout(listOf("a.dock"), listOf(listOf(HomeEntry.Folder("Mathe", listOf("a.folder")))), allApps = false)
    private var kiosk = emptySet<String>()
    private var blocked = emptySet<String>()
    private val home = SchoolHome(device, state, { layout }, { offered }, { listOf("a.browser") }, { kiosk }, { blocked })

    @Test
    fun `only what stands on the start screen can be opened`() {
        home.apply()
        assertEquals(setOf("a.game", "a.chat", "a.browser"), device.suspended)
        offered += "a.new"
        home.apply()
        assertEquals("a new app too", setOf("a.game", "a.chat", "a.browser", "a.new"), device.suspended)
        layout = layout!!.copy(allApps = true)
        home.apply()
        assertEquals(emptySet<String>(), device.suspended)
    }

    @Test
    fun `a website brings its browser`() {
        layout = HomeLayout(pages = listOf(listOf(HomeEntry.Item("https://anton.app"))), allApps = false)
        home.apply()
        assertEquals(setOf("a.dock", "a.folder", "a.game", "a.chat"), device.suspended)
    }

    @Test
    fun `a kiosk may open another app`() {
        home.apply()
        home.apply(alsoOpen = setOf("a.game")) // just before it begins
        assertEquals(setOf("a.chat", "a.browser"), device.suspended)
        kiosk = setOf("a.game")
        home.apply()
        assertEquals(setOf("a.chat", "a.browser"), device.suspended)
        kiosk = emptySet()
        home.apply()
        assertEquals(setOf("a.game", "a.chat", "a.browser"), device.suspended)
    }

    @Test
    fun `what the classroom pauses stays paused`() {
        home.apply()
        blocked = setOf("a.chat")
        layout = null
        home.apply()
        assertEquals(setOf("a.chat"), device.suspended)
        assertEquals(emptySet<String>(), state.pausedApps)
    }

    @Test
    fun `nothing stays paused when the tablet is given back`() {
        home.apply()
        home.releaseAll()
        assertEquals(emptySet<String>(), device.suspended)
    }
}
