package io.github.wi_wissen.goldfish

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.setup.GuidedSwitch
import io.github.wi_wissen.goldfish.setup.GuidedSwitches
import io.github.wi_wissen.goldfish.store.LocalState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, qualifiers = "de-w1280dp-h800dp-land-mdpi")
class GuidedSwitchesTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private val on = mutableSetOf<GuidedSwitch>()
    private var completed = 0
    private var steps = 0
    private val state = LocalState(app)
    private fun switches() = GuidedSwitches(state, on::contains) { complete -> if (complete) completed++ else steps++ }

    @Test
    fun `keep the setup open until all were on, also after a restart, and then never again`() {
        state.finished = true
        state.switchesPending = true
        assertEquals(GuidedSwitch.entries, switches().check())
        val restarted = switches()
        assertEquals("before anybody has looked", GuidedSwitch.entries, restarted.missing.value)
        on += GuidedSwitch.entries.first()
        assertEquals(GuidedSwitch.entries.drop(1), restarted.check())
        restarted.check()
        assertEquals("Guppy comes back once for the next one", 1, steps)
        assertEquals(0, completed)
        on += GuidedSwitch.entries
        assertTrue(restarted.check().isEmpty())
        assertFalse(restarted.pending)
        restarted.check()
        assertEquals(1, completed)
        on.clear()
        assertTrue("lost later, the tablet goes on working", restarted.check().isEmpty() && switches().missing.value.isEmpty())
        assertEquals(1, completed)
    }

    @Test
    fun `the access to notifications is asked for on its own page`() {
        val page = GuidedSwitch.NOTIFICATIONS.open(app)
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS, page.action)
        assertEquals("${app.packageName}/io.github.wi_wissen.goldfish.notices.NoticeListener", page.getStringExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME))
    }

    @Test
    fun `a switch that is on counts, even if its service is away at this moment`() {
        app.graph.state.finished = true
        app.graph.state.switchesPending = true
        app.device.accessibilityOn = true
        assertNull("no service runs in this test", GuppyAccessibilityService.instance.value)
        assertEquals(listOf(GuidedSwitch.NOTIFICATIONS), app.graph.switches.check())
    }

    @Test
    fun `a tablet set up before this rule stays as it is`() {
        state.finished = true
        assertTrue(switches().check().isEmpty())
        assertEquals(0, completed)
    }

    @Test
    fun `the home screen shows nothing else, and leads to Android's page and to the admin`() {
        val graph = app.graph
        graph.config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.NETDRIVES to DRIVES, ConfigFile.ANDROID to KIOSK)
        graph.state.finished = true
        graph.state.switchesPending = true
        graph.state.lastResetBoot = graph.bootCount()
        graph.newSession.value = true
        graph.applySettings()
        app.device.accessibilityOn = false // after a setup with a QR code Guppy cannot switch it on
        assertNull("a kiosk would close Android's page", graph.kiosk.screen.value.kiosk)
        assertFalse("nor are the settings closed", graph.settingsGuard.isClosed)
        val home = Intent(app as Context, HomeActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        ActivityScenario.launch<HomeActivity>(home).use { page ->
            // The page is read from the storage in the background.
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Fast fertig").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Fast fertig").assertIsDisplayed()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            page.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("Fast fertig").assertIsDisplayed()
            assertNull("no sign-in above it", shadowOf(app).nextStartedActivity)
            compose.onNodeWithText("Einstellung öffnen").performClick()
            assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(app).nextStartedActivity.action)
            compose.onNodeWithText("Geräte-Einrichtung").performClick()
            assertEquals(AdminActivity::class.java.name, shadowOf(app).nextStartedActivity.component?.className)
        }
    }

    private companion object {
        const val DRIVES = """{"version": 1, "services": [{"name": "School", "drives": [{"name": "Home", "url": "dav://10.0.0.2/", "personal": true}]}]}"""
        const val KIOSK = """{"version": 1, "kiosk": {"enabled": true, "packages": ["org.a"]}}"""
    }
}
