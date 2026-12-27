package io.github.wi_wissen.goldfish

import android.os.UserManager
import io.github.wi_wissen.goldfish.admin.SettingsGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsGuardTest {
    private val settings = "com.android.settings"
    private val device = FakeDevice()
    private var mayClose = true
    private val guard = SettingsGuard(device, { settings }) { mayClose }

    @Test
    fun `suspended where Android allows it`() {
        guard.close()
        assertEquals(setOf(settings), device.suspended)
        assertFalse(guard.leadsAway)
        assertEquals(SettingsGuard.rules().toSet(), device.restrictions)
        guard.open()
        assertTrue(device.suspended.isEmpty() && device.restrictions.isEmpty())
    }

    @Test
    fun `where Android refuses it the service leads away`() {
        device.notSuspendable += settings
        guard.close()
        assertTrue(guard.leadsAway)
        assertTrue(UserManager.DISALLOW_CONFIG_WIFI in device.restrictions)
        guard.open()
        assertFalse(guard.leadsAway)
        assertTrue(device.restrictions.isEmpty())
    }

    @Test
    fun `before the session has begun they are open, also those closed before the restart`() {
        guard.close()
        mayClose = false
        SettingsGuard(device, { settings }) { mayClose }.close()
        assertTrue(device.suspended.isEmpty() && device.restrictions.isEmpty())
        guard.close() // the tablet has become one of a teacher
        assertFalse(guard.leadsAway)
    }

    @Test
    fun `one refused rule does not stop the others`() {
        device.broken += "restriction " + UserManager.DISALLOW_CONFIG_WIFI
        guard.close()
        assertEquals(setOf(settings), device.suspended)
        assertEquals(SettingsGuard.rules().toSet() - UserManager.DISALLOW_CONFIG_WIFI, device.restrictions)
    }

    @Test
    fun `what a pupil may need stays free`() {
        val rules = SettingsGuard.rules(36)
        listOf(UserManager.DISALLOW_CONFIG_BRIGHTNESS, UserManager.DISALLOW_ADJUST_VOLUME, UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT)
            .forEach { assertFalse(it, it in rules) }
    }
}
