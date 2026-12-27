package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.capture.DisplayInUse
import org.junit.Assert.assertEquals
import org.junit.Test

class DisplayInUseTest {
    private val there = mutableSetOf(0, 2)
    private val inUse = DisplayInUse { it in there }

    @Test
    fun `without an answer it is the display from before`() {
        assertEquals(0, inUse.after(null))
        assertEquals(2, inUse.after(2))
        assertEquals(2, inUse.after(null))
        assertEquals(0, inUse.after(0))
        assertEquals(0, inUse.after(null))
    }

    @Test
    fun `a monitor that is gone is not in use, although Android does not answer`() {
        inUse.after(2)
        there -= 2
        assertEquals(0, inUse.after(null))
        there += 2
        assertEquals("the same number again is another monitor", 0, inUse.after(null))
    }

    @Test
    fun `a monitor that is gone is not in use, although Android still names it`() {
        inUse.after(2)
        there -= 2
        assertEquals(0, inUse.after(2))
    }
}
