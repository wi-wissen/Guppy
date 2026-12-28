package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.admin.OwnRight
import io.github.wi_wissen.goldfish.look.ReadingAids
import io.github.wi_wissen.goldfish.ui.Aids
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ReadingAidsTest {
    private val device = FakeDevice()
    private val aids = ReadingAids(device, CoroutineScope(SupervisorJob() + Dispatchers.Default))

    private fun until(condition: () -> Boolean) {
        repeat(300) { if (condition()) return else Thread.sleep(10) }
        assertTrue("${device.calls} ${aids.state.value}", condition())
    }

    private val sizes get() = device.calls.filter { it.startsWith("font_scale") }

    @Test
    fun `only the last size of a slider goes to Android`() {
        aids.refresh()
        for (size in listOf(1.15f, 1.3f, 1.5f)) aids.set(aids.state.value!!.copy(fontScale = size))
        assertEquals("the page shows it at once", 1.5f, aids.state.value!!.fontScale)
        until { device.fontScale == 1.5f }
        assertEquals(1, sizes.size)
        aids.set(aids.state.value!!.copy(magnification = true))
        until { device.isMagnificationOn }
        assertEquals(1, sizes.size)
    }

    @Test
    fun `nothing stays for the next, also what was on its way`() {
        aids.refresh()
        aids.set(Aids(2f, true))
        aids.reset()
        Thread.sleep(ReadingAids.PAUSE_MS + 300)
        assertEquals(Aids(1f, false), aids.state.value)
        assertEquals(1f, device.fontScale)
    }

    @Test
    fun `without the right from the cable there is the text size alone, and without any nothing`() {
        device.canSetAids = false
        device.rights.clear()
        aids.refresh()
        assertNull(aids.state.value)
        aids.set(Aids(1.3f))
        assertNull(aids.state.value)
        device.grantOwn(OwnRight.SETTINGS)
        aids.refresh()
        assertEquals(Aids(1f, null), aids.state.value)
        aids.set(Aids(1.3f, null))
        until { device.fontScale == 1.3f }
    }

    @Test
    fun `the page shows again what holds when Android refuses`() {
        aids.refresh()
        device.broken += "font_scale"
        aids.set(Aids(1.3f, false))
        until { aids.refused.value }
        assertEquals(1f, aids.state.value!!.fontScale)
    }
}
