package io.github.wi_wissen.goldfish

import androidx.test.core.app.ApplicationProvider
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.setup.SetupStore
import io.github.wi_wissen.goldfish.setup.Station
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class StationTest {
    @get:Rule val folder = TemporaryFolder()
    private val device = FakeDevice()
    private val state = LocalState(ApplicationProvider.getApplicationContext())
    private val staged by lazy { SetupStore(folder.root.resolve("setup"), testBox()) }
    private var boot = 1
    private val minute = 60_000L

    private fun TestScope.station() = Station(backgroundScope, device, staged, state, { boot }) { currentTime }

    private fun send(file: ConfigFile, text: String) = staged.write(file.fileName, text.byteInputStream())

    private fun usb() = device.calls.filter { it.startsWith("usb") }

    @Test
    fun `lets a computer in for half an hour, counted from the last word of it`() = runTest {
        val station = station()
        station.open()
        assertEquals("only after a QR code without settings", emptyList<String>(), device.calls)
        station.begin()
        assertEquals(listOf("home true", "usb true"), device.calls)
        assertTrue(station.isOpen.value && station.isWaiting)
        assertNull(station.name.value)
        advanceTimeBy(29 * minute)
        send(ConfigFile.ADMIN, ADMIN_JSON)
        send(ConfigFile.DEVICE, """{"version": 1, "room": "r204", "number": "07"}""")
        station.touched()
        assertEquals("r204-07", station.name.value)
        advanceTimeBy(29 * minute)
        assertTrue(station.isOpen.value)
        advanceTimeBy(2 * minute)
        assertFalse(station.isOpen.value)
        assertNull(station.name.value)
        assertFalse("the password does not stay", staged.hasFiles())
        assertEquals(listOf("usb true", "usb false"), usb())
        station.open() // plugged in, or the button
        assertTrue(station.isOpen.value)
    }

    @Test
    fun `an update of the app keeps the time, a restart begins anew`() = runTest {
        station().begin()
        advanceTimeBy(10 * minute)
        val updated = station()
        updated.appear()
        assertTrue(updated.isOpen.value)
        advanceTimeBy(21 * minute)
        assertFalse(updated.isOpen.value)
        val late = station()
        late.appear()
        assertFalse("over is over", late.isOpen.value)
        boot = 2
        late.appear()
        assertTrue(late.isOpen.value)
    }

    @Test
    fun `is over with the finish`() = runTest {
        val station = station()
        station.begin()
        state.finished = true
        station.end()
        device.calls.clear()
        advanceTimeBy(60 * minute)
        station.appear()
        station.open()
        station.touched()
        station.begin()
        assertEquals(emptyList<String>(), device.calls)
        assertFalse(station.isOpen.value || state.station)
    }

    @Test
    fun `a maker that refuses the switch does not end the app`() = runTest {
        device.broken += "usb true"
        val station = station()
        station.begin()
        assertTrue(station.isWaiting)
    }
}
