package io.github.wi_wissen.goldfish

import android.os.UserManager
import io.github.wi_wissen.goldfish.admin.PermissionPages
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
    private val guard = SettingsGuard(device, { settings }, { mayClose })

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
        SettingsGuard(device, { settings }, { mayClose }).close()
        assertTrue(device.suspended.isEmpty() && device.restrictions.isEmpty())
        guard.close() // the tablet has become one of a teacher
        assertFalse(guard.leadsAway)
    }

    @Test
    fun `the quick settings close and open with them`() {
        guard.close()
        assertTrue(device.statusBarOff)
        assertTrue(guard.isStatusBarClosed.value)
        guard.open()
        assertFalse(device.statusBarOff)
        assertFalse(guard.statusBarRefused)
        device.broken += "status_bar true"
        guard.close()
        assertTrue("the admin sees it as a gap", guard.statusBarRefused)
        assertFalse(guard.isStatusBarClosed.value)
        assertTrue(guard.isClosed)
    }

    @Test
    fun `on a teacher's tablet the settings stay open, but the bar is closed`() {
        var set = true
        val guard = SettingsGuard(device, { settings }, { false }, { set })
        guard.close()
        assertTrue(device.statusBarOff && guard.isStatusBarClosed.value)
        assertFalse(guard.isClosed)
        assertTrue(device.suspended.isEmpty() && device.restrictions.isEmpty())
        guard.open()
        assertFalse("for an admin", device.statusBarOff)
        guard.close()
        assertTrue(device.statusBarOff)
        set = false
        guard.close()
        assertFalse("given back", device.statusBarOff || guard.isStatusBarClosed.value)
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

    @Test
    fun `pages of the app for permissions are told from its questions and from other apps`() {
        val permissions = PermissionPages.PACKAGES.first()
        val texts = mapOf(
            "app_name" to "Permission controller",
            "safety_center_dashboard_page_title" to "Security & privacy",
            "default_apps" to "Default apps",
            "unused_apps" to "Permission controller",
        )
        val pages = PermissionPages(texts::get)
        assertEquals(setOf("Security & privacy", "Default apps"), pages.titles())
        assertTrue("Android hides its content", pages.isPage("Security & privacy") { null })
        assertTrue("Android 11 shows it", pages.isPage("Default apps") { permissions })
        assertFalse("the question whether an app may use the camera", pages.isPage("Permission controller") { null })
        assertFalse("another app with the same title", pages.isPage("Default apps") { "org.example" })
        assertFalse(pages.isPage(null) { null })
        assertEquals("the admin is told what stays open", listOf("app_permissions"), pages.missing(36))
        assertEquals(listOf("default_apps", "app_permissions", "safety_center_dashboard_page_title"), PermissionPages { null }.missing(36))
        assertEquals("Android 11 has no such page", listOf("default_apps", "app_permissions"), PermissionPages { null }.missing(30))
    }
}
