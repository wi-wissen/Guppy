package io.github.wi_wissen.goldfish

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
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

/** The home screen before and right after a setup, and what only a person can switch on. */
@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, qualifiers = "de-w1280dp-h800dp-land-mdpi")
class AfterSetupTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private val graph get() = app.graph

    private fun launchHome() = ActivityScenario.launch<HomeActivity>(
        Intent(app as Context, HomeActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
    )

    /** The page is read from the storage in the background. */
    private fun appears(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun setUp() {
        shadowOf(app.packageManager).installPackage(
            PackageInfo().apply { packageName = "org.a"; applicationInfo = ApplicationInfo().apply { packageName = "org.a"; flags = ApplicationInfo.FLAG_INSTALLED } },
        ) // a kiosk of nothing is none
        graph.config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.NETDRIVES to DRIVES, ConfigFile.ANDROID to KIOSK)
        graph.state.finished = true
        graph.state.lastResetBoot = graph.bootCount()
    }

    @Test
    fun `the access to notifications is asked for on its own page`() {
        val page = GuidedSwitch.NOTIFICATIONS.open(app)
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS, page.action)
        assertEquals("${app.packageName}/io.github.wi_wissen.goldfish.notices.NoticeListener", page.getStringExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME))
    }

    @Test
    fun `a switch that is on counts, even if its service is away at this moment`() {
        app.device.accessibilityOn = true
        assertNull("no service runs in this test", GuppyAccessibilityService.instance.value)
        assertEquals(listOf(GuidedSwitch.NOTIFICATIONS), graph.missingSwitches())
    }

    @Test
    fun `without the switches the tablet is finished and closed`() {
        setUp()
        graph.applySettings()
        app.device.accessibilityOn = false // after a setup with a QR code Guppy cannot switch it on
        assertEquals(setOf("org.a"), graph.kiosk.screen.value.kiosk)
        assertTrue(graph.settingsGuard.isClosed)
        assertFalse("nobody is reminded of what never was on", GuidedSwitch.entries.any(graph::isLost))
        graph.state.switchesSeen = setOf(GuidedSwitch.REMOTE_CONTROL.id)
        assertTrue("but of what is lost", graph.isLost(GuidedSwitch.REMOTE_CONTROL))
    }

    @Test
    fun `shows its name until somebody has seen it, and names what can follow`() {
        LocalState(app).nameToShow = true // as after a restart
        setUp()
        graph.newSession.value = true
        graph.applySettings()
        app.device.accessibilityOn = false
        assertNull("the only app of a kiosk would open above it", graph.kiosk.screen.value.kiosk)
        launchHome().use { page ->
            appears(NAME)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            page.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText(NAME).assertIsDisplayed()
            assertNull("no sign-in above it", shadowOf(app).nextStartedActivity)
            compose.onNodeWithText("Lässt sich jederzeit in der Geräte-Einrichtung ergänzen: Fernsteuerung, Benachrichtigungen.").assertIsDisplayed()
            compose.onNodeWithText("Fertig").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Fertig").fetchSemanticsNodes().isEmpty() }
            assertFalse(graph.state.nameToShow)
            assertEquals(setOf("org.a"), graph.kiosk.screen.value.kiosk)
        }
    }

    @Test
    fun `after a QR code without settings the home screen waits for the cable`() {
        graph.station.begin()
        launchHome().use {
            appears("Dieses Tablet mit dem Computer verbinden")
            assertTrue("usb true" in app.device.calls)
            graph.setupStore.write("device.json", DEVICE_JSON.byteInputStream())
            graph.station.touched()
            appears(NAME)
        }
    }

    private companion object {
        const val NAME = "r204-07"
        const val DRIVES = """{"version": 1, "services": [{"name": "School", "drives": [{"name": "Home", "url": "dav://10.0.0.2/", "personal": true}]}]}"""
        const val KIOSK = """{"version": 1, "kiosk": {"enabled": true, "packages": ["org.a"]}}"""
    }
}
