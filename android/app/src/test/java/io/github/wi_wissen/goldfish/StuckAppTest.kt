package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.admin.StuckApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StuckAppTest {
    private var now = 100_000L
    private val stuck = StuckApp { now }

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
