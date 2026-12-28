package io.github.wi_wissen.goldfish

import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import io.github.wi_wissen.goldfish.admin.AdminNotice
import io.github.wi_wissen.goldfish.admin.AdminNotice.Page
import io.github.wi_wissen.goldfish.admin.AndroidBar
import io.github.wi_wissen.goldfish.admin.KeptSettings
import io.github.wi_wissen.goldfish.admin.PermissionPages
import io.github.wi_wissen.goldfish.admin.SettingsGuard
import io.github.wi_wissen.goldfish.admin.SystemPages
import io.github.wi_wissen.goldfish.store.LocalState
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
    private val state = LocalState(ApplicationProvider.getApplicationContext())
    private var isSession = true
    private val bar = AndroidBar(device) { isSession }
    private val kept = KeptSettings(device, state)
    private val guard = SettingsGuard(device, { settings }, bar, kept) { mayClose }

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
        SettingsGuard(device, { settings }, bar, kept) { mayClose }.close()
        assertTrue(device.suspended.isEmpty() && device.restrictions.isEmpty())
        guard.close() // the tablet has become one of a teacher
        assertFalse(guard.leadsAway)
    }

    @Test
    fun `Android's bar is closed for everybody, but not before the session, and not for an admin`() {
        guard.close()
        assertTrue(device.statusBarOff && bar.isClosed.value)
        guard.open()
        assertFalse(device.statusBarOff || bar.isClosed.value)
        mayClose = false // the tablet of a teacher
        guard.close()
        assertTrue(device.statusBarOff && bar.isClosed.value)
        assertTrue("its settings stay open", device.restrictions.isEmpty())
        guard.open()
        assertFalse("for an admin there too", device.statusBarOff || bar.isClosed.value)
        guard.close()
        isSession = false // a further account
        guard.close()
        assertFalse(device.statusBarOff || bar.isClosed.value)
    }

    @Test
    fun `one that a stopped app has left closed is opened`() {
        device.statusBarOff = true
        isSession = false
        guard.close()
        assertFalse(device.statusBarOff)
    }

    @Test
    fun `where Android refuses to close its bar, Guppy offers none of its own`() {
        device.broken += "status_bar true"
        guard.close()
        assertFalse(bar.isClosed.value)
        assertTrue("and the settings are closed all the same", guard.isClosed)
    }

    @Test
    fun `what a pupil has changed is put back, what an admin has changed stays`() {
        val timeout = "screen_off_timeout"
        val keyboards = "enabled_input_methods"
        device.androidSettings += mapOf(timeout to "60000", keyboards to "gboard:voice")
        guard.close()
        device.androidSettings += mapOf(timeout to "1800000", keyboards to "gboard", "accessibility_display_inversion_enabled" to "1")
        SettingsGuard(device, { settings }, bar, KeptSettings(device, state)) { true }.close() // the app was updated meanwhile
        kept.restore()
        assertEquals("60000", device.androidSettings[timeout])
        assertEquals("gboard:voice", device.androidSettings[keyboards])
        assertEquals("not set before", null, device.androidSettings["accessibility_display_inversion_enabled"])
        guard.open()
        device.androidSettings[timeout] = "120000"
        guard.close()
        device.androidSettings[timeout] = "15000"
        kept.restore()
        assertEquals("120000", device.androidSettings[timeout])
    }

    @Test
    fun `a setting that cannot be read is left alone, and all others are put back`() {
        device.unreadable += "disabled_system_input_methods"
        device.androidSettings += mapOf("screen_off_timeout" to "60000", "disabled_system_input_methods" to "voice")
        guard.close()
        device.androidSettings += mapOf("screen_off_timeout" to "1800000", "night_display_activated" to "1")
        kept.restore()
        assertEquals("60000", device.androidSettings["screen_off_timeout"])
        assertEquals(null, device.androidSettings["night_display_activated"])
        assertEquals("voice", device.androidSettings["disabled_system_input_methods"])
    }

    @Test
    fun `without the right of the cable only a part can be put back, and one refusal stops nothing`() {
        device.canSetAids = false
        device.androidSettings += mapOf("screen_off_timeout" to "60000", "enabled_input_methods" to "gboard:voice")
        guard.close()
        device.androidSettings += mapOf("screen_off_timeout" to "1", "enabled_input_methods" to "gboard", "time_12_24" to "12")
        device.broken += "setting screen_off_timeout"
        kept.restore()
        assertEquals("gboard", device.androidSettings["enabled_input_methods"])
        assertEquals(null, device.androidSettings["time_12_24"])
        assertTrue("do_not_disturb_off" in device.calls)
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
    fun `settings of other parts of Android, but not of the apps on the start screen`() {
        val gms = "com.google.android.gms"
        val talkback = "com.google.android.marvin.talkback"
        val pages = SystemPages(isPartOfAndroid = { it != "org.example.reader" }, isOnStartScreen = { it == "com.android.chrome" }, aids = { setOf(talkback) })
        assertTrue(pages.isSetting(gms, "$gms.autofill.ui.settings.AutofillModernSettingsActivity"))
        assertTrue(pages.isSetting(gms, "$gms.update.SystemUpdateActivity"))
        assertTrue(pages.isSetting(gms, "$gms.auth.uiflows.addaccount.AccountIntroActivity"))
        assertTrue(pages.isSetting("com.google.android.inputmethod.latin", "com.google.android.apps.inputmethod.latin.preference.SettingsActivity"))
        assertTrue(pages.isSetting("com.android.storagemanager", "com.android.storagemanager.deletionhelper.DeletionHelperActivity"))
        assertFalse("an aid", pages.isSetting(talkback, "com.android.talkback.TalkBackPreferencesActivity"))
        assertFalse("its own, gone after the reset", pages.isSetting("com.android.chrome", "org.chromium.chrome.browser.settings.SettingsActivity"))
        assertFalse("an app of the school", pages.isSetting("org.example.reader", "org.example.reader.SettingsActivity"))
        val permissions = PermissionPages.PACKAGES.first()
        assertTrue(pages.isSetting(permissions, "com.android.permissioncontroller.permission.ui.ManagePermissionsActivity"))
        assertFalse("the question of an app", pages.isSetting(permissions, "com.android.permissioncontroller.permission.ui.GrantPermissionsActivity"))
        assertFalse("the file dialog", pages.isSetting("com.google.android.documentsui", "com.android.documentsui.picker.PickActivity"))
        assertFalse("printing", pages.isSetting("com.android.printspooler", "com.android.printspooler.ui.PrintActivity"))
    }

    @Test
    fun `a notice of the admin throws nobody out of an app, the pages behind it do`() {
        val dialog = "androidx.appcompat.app.AlertDialog"
        val name = "com.android.settings.enterprise.ActionDisabledByAdminDialog"
        val behind = "com.android.settings.applications.specialaccess.deviceadmin.DeviceAdminAdd"
        // Both orders were seen on Android 11 and 16.
        assertEquals(listOf(Page.DIALOG, Page.NOTICE, Page.NOTICE), AdminNotice().run { listOf(dialog, name, dialog).map(::judge) })
        assertEquals(listOf(Page.NOTICE, Page.NOTICE, Page.SETTINGS, Page.DIALOG), AdminNotice().run { listOf(name, dialog, behind, dialog).map(::judge) })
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
        assertEquals(listOf("default_apps", "app_permissions", "safety_center_dashboard_page_title"), PermissionPages({ null }).missing(36))
        assertEquals("Android 11 has no such page", listOf("default_apps", "app_permissions"), PermissionPages({ null }).missing(30))
    }
}
