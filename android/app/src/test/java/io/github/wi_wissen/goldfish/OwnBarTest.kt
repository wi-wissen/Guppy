package io.github.wi_wissen.goldfish

import android.app.Notification
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.admin.Radios
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.BlockNotes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** What Guppy adds to Android's own bar and quick settings. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class OwnBarTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val device = FakeDevice()

    private fun wifi(before: Int, now: Int) =
        Intent(WifiManager.WIFI_STATE_CHANGED_ACTION).putExtra(WifiManager.EXTRA_PREVIOUS_WIFI_STATE, before).putExtra(WifiManager.EXTRA_WIFI_STATE, now)

    @Test
    fun `what a pupil switches off comes back`() = runTest {
        val radios = Radios(context, device, this) { true }
        radios.onChange(wifi(WifiManager.WIFI_STATE_ENABLED, WifiManager.WIFI_STATE_DISABLING))
        radios.onChange(Intent(BluetoothAdapter.ACTION_STATE_CHANGED).putExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.STATE_TURNING_OFF))
        advanceUntilIdle()
        assertTrue("not before it is off", device.calls.isEmpty())
        radios.onChange(wifi(WifiManager.WIFI_STATE_DISABLING, WifiManager.WIFI_STATE_DISABLED))
        radios.onChange(Intent(BluetoothAdapter.ACTION_STATE_CHANGED).putExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.STATE_OFF))
        advanceUntilIdle()
        assertEquals(listOf("wifi_on", "bluetooth_on"), device.calls)
    }

    @Test
    fun `an admin may switch them off, and one that refuses does no harm`() = runTest {
        var isKept = false
        val radios = Radios(context, device, this) { isKept }
        radios.onChange(wifi(WifiManager.WIFI_STATE_DISABLING, WifiManager.WIFI_STATE_DISABLED))
        advanceUntilIdle()
        assertTrue(device.calls.isEmpty())
        isKept = true
        device.broken += "wifi_on"
        radios.onChange(wifi(WifiManager.WIFI_STATE_DISABLING, WifiManager.WIFI_STATE_DISABLED))
        advanceUntilIdle()
        assertEquals("tried once, not for ever", listOf("wifi_on"), device.calls)
    }

    @Test
    fun `three icons at most, and every block is named`() {
        val notes = BlockNotes.notes(Block.entries.toSet())
        assertEquals(3, notes.size)
        assertEquals(Block.entries.toSet(), notes.flatMap { it.blocks }.toSet())
        assertEquals(listOf(listOf(Block.STORAGE)), BlockNotes.notes(setOf(Block.STORAGE)).map { it.blocks })
        assertTrue(BlockNotes.notes(emptySet()).isEmpty())
    }

    @Test
    fun `the icons come and go with the blocks, and stay beside each other`() = runTest {
        val active = MutableStateFlow(setOf(Block.INTERNET, Block.DRIVES, Block.LOCALSEND))
        val manager = context.getSystemService(NotificationManager::class.java)
        BlockNotes(context, active).follow(backgroundScope)
        runCurrent()
        val shown = manager.activeNotifications.map { it.notification }
        assertEquals(2, shown.size)
        assertTrue(shown.all { it.flags and Notification.FLAG_ONGOING_EVENT != 0 })
        assertEquals("a group of its own for each", 2, shown.map { it.group }.toSet().size)
        assertEquals(setOf(context.getString(R.string.block_internet), context.getString(R.string.block_drives) + ", " + context.getString(R.string.block_localsend)), shown.map { it.extras.getString(Notification.EXTRA_TITLE) }.toSet())
        active.value = emptySet()
        runCurrent()
        assertTrue(manager.activeNotifications.isEmpty())
    }
}
