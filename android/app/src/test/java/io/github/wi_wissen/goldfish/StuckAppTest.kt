package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.admin.StuckApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StuckAppTest {
    private var now = 100_000L
    private val stuck = StuckApp { now }

    @Test
    fun `the old page may come up once more while the app starts anew`() {
        assertFalse(stuck.isStartingAnew)
        assertNull(stuck.onLedAway())
        assertFalse("no app is about to start", stuck.isStartingAnew)
        stuck.onOpened("gallery")
        assertEquals("gallery", stuck.onLedAway())
        now += 500
        assertTrue("already before it starts", stuck.isStartingAnew)
        stuck.onStartedAnew()
        now += 300 // measured in the emulator
        assertTrue(stuck.isStartingAnew)
        now += StuckApp.CLOSING_MS
        assertFalse("a page that is there now came later", stuck.isStartingAnew)
    }

    @Test
    fun `starts an app anew only if the settings came with it`() {
        assertNull("nothing was opened", stuck.onLedAway())
        stuck.onOpened("gallery")
        now += 1_000
        assertEquals("gallery", stuck.onLedAway())
        assertNull("only once, an app that always opens them must not go round and round", stuck.onLedAway())

        stuck.onOpened("gallery")
        now += StuckApp.SOON_MS + 1
        assertNull("somebody has been working in it, nothing is thrown away", stuck.onLedAway())
        stuck.onOpened("gallery")
        assertEquals("the next opening tells", "gallery", stuck.onLedAway())
    }
}
