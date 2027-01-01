package io.github.wi_wissen.goldfish

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.devicetest.TestItem
import io.github.wi_wissen.goldfish.store.AdminAuth
import io.github.wi_wissen.goldfish.store.AdminRight
import io.github.wi_wissen.goldfish.store.PasswordHash
import io.github.wi_wissen.goldfish.store.PasswordHashes
import io.github.wi_wissen.goldfish.ui.AdminActions
import io.github.wi_wissen.goldfish.ui.MissingRight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** "Geräte-Einrichtung" with each of the two passwords: the actions themselves, not the buttons on the pages. */
@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class)
class AdminRightsTest {
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private val graph = app.graph
    private val page by lazy { Robolectric.buildActivity(AdminActivity::class.java).setup().get() }
    private val needsMain = app.getString(R.string.needs_main)

    private fun setUp() {
        graph.state.finished = true
        graph.config.fill(
            ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.NETWORK to NETWORK_JSON, ConfigFile.ANDROID to """{"version": 1, "apps": []}""",
            passwords = PasswordHashes(PasswordHash.create("for lessons", 1000), PasswordHash.create("for everything", 1000)),
        )
        val paired = """{"version": 1, "address": "10.0.0.2", "fingerprint": "${"ab".repeat(32)}", "name": "server", "token": "example-token"}"""
        graph.config.putSecret("server-state", paired.toByteArray())
    }

    private fun open(password: String): AdminActions {
        setUp()
        runBlocking { page.enter((graph.auth.check(password) as AdminAuth.Result.Ok).right) }
        idle()
        return page.actions
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!condition()) {
            assertTrue(what, System.nanoTime() < end)
            idle()
            Thread.sleep(10)
        }
    }

    /** Everything that is not for teaching, called directly. Nothing of it may happen. */
    private fun refusesWhatNeedsTheMainPassword(actions: AdminActions) = runBlocking {
        val before = app.device.calls.toList()
        assertEquals(needsMain, actions.saveDevice("r1", "1", teacher = true))
        assertEquals(needsMain, actions.saveWifi("Other", "", hidden = false))
        assertEquals(null to needsMain, actions.inspectServer("10.0.0.2"))
        assertEquals(needsMain, actions.pairServer("example-secret".toCharArray()))
        actions.unpairServer()
        assertEquals(needsMain, actions.addAccount("Frau Weber", "example"))
        assertEquals(needsMain, actions.removeAccount("Frau Weber"))
        actions.setUsbOpen(true)
        actions.chooseKey()
        actions.openSettings()
        MissingRight.entries.forEach(actions::askRight)
        assertFalse(actions.removeManagement())
        Thread.sleep(200) // what would go on in the background
        idle()

        val settings = graph.config.settings()!!
        assertEquals("r204-07", settings.device.name)
        assertEquals(DeviceRole.PUPIL, settings.device.role)
        assertEquals("School", settings.network!!.wifi!!.ssid)
        assertNotNull("still paired", graph.server.pairing)
        assertTrue(graph.accounts.list.value.isEmpty())
        assertFalse(graph.policies.usbOpen)
        assertNull("no page of Android opens", shadowOf(page).nextStartedActivity)
        assertTrue(app.device.isDeviceOwner)
        assertEquals("nothing on the tablet has changed", before, app.device.calls.toList())
    }

    @Test
    fun `the admin password opens nothing that needs the main password`() = refusesWhatNeedsTheMainPassword(open("for lessons"))

    @Test
    fun `without a password nothing at all happens`() {
        setUp()
        val actions = page.actions
        refusesWhatNeedsTheMainPassword(actions)
        runBlocking { assertEquals(needsMain, actions.saveKiosk(true, setOf("org.example.app"))) }
        actions.reboot()
        actions.reset()
        actions.startKiosk(setOf("org.example.app"))
        actions.chooseApp()
        assertFalse("reboot" in app.device.calls)
        assertFalse(graph.config.settings()!!.android.kiosk.enabled)
        assertNull(shadowOf(page).nextStartedActivity)
    }

    @Test
    fun `the admin password is enough for teaching`() {
        val actions = open("for lessons")
        runBlocking { assertNull(actions.saveKiosk(true, setOf("org.example.app"))) }
        assertTrue(graph.config.settings()!!.android.kiosk.enabled)
        actions.noteTest(TestItem.LOCK_PAGE, true)
        assertTrue(graph.deviceTest.results().isNotEmpty())
        actions.chooseApp()
        assertNotNull("the file of an app", shadowOf(page).nextStartedActivity)
        actions.reboot()
        assertTrue("reboot" in app.device.calls)
    }

    @Test
    fun `the main password opens everything`() = runBlocking {
        val actions = open("for everything")
        assertNull(actions.saveDevice("r204", "09", teacher = false))
        assertEquals("r204-09", graph.config.settings()!!.device.name)
        assertNull(actions.saveWifi("Other", "", hidden = false))
        assertEquals("Other", graph.config.settings()!!.network!!.wifi!!.ssid)
        assertNull(actions.saveKiosk(true, setOf("org.example.app")))
        actions.setUsbOpen(true)
        until("USB is open") { graph.policies.usbOpen }
        actions.chooseKey()
        assertNotNull(shadowOf(page).nextStartedActivity)
        actions.openSettings()
        assertEquals(android.provider.Settings.ACTION_SETTINGS, shadowOf(page).nextStartedActivity.action)
        actions.unpairServer()
        assertNull(graph.server.pairing)
        // It ends on the main thread, which is the one of this test.
        val removed = CoroutineScope(Dispatchers.Default).async { actions.removeManagement() }
        until("the tablet is given back") { removed.isCompleted }
        assertTrue(removed.await())
        assertFalse(app.device.isDeviceOwner)
    }

    @Test
    fun `only the main password opens Android's settings on the way in`() {
        setUp()
        graph.state.lastResetBoot = graph.bootCount() // a session has begun
        graph.settingsGuard.close()
        assertTrue(graph.settingsGuard.isClosed)
        runBlocking { page.enter(AdminRight.ADMIN) }
        assertTrue(graph.settingsGuard.isClosed)
        runBlocking { page.enter(AdminRight.MAIN) }
        assertFalse(graph.settingsGuard.isClosed)
    }

    @Test
    fun `back to the password for the main one`() {
        val actions = open("for lessons")
        actions.askMain()
        idle()
        runBlocking { assertEquals("closed until then", needsMain, actions.saveKiosk(true, setOf("org.example.app"))) }
        assertFalse(page.isFinishing)
    }
}
