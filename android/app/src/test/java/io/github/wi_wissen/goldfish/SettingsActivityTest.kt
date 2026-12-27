package io.github.wi_wissen.goldfish

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.Style
import io.github.wi_wissen.goldfish.files.SignInAnswer
import io.github.wi_wissen.goldfish.reset.ResetState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Einstellungen" with the tablet behind it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w1280dp-h800dp-land-mdpi", application = TestApp::class)
class SettingsActivityTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<TestApp>()

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `choosing dark and signing out`() {
        val graph = app.graph
        graph.config.fill(
            ConfigFile.DEVICE to DEVICE_JSON,
            ConfigFile.NETDRIVES to """{"version": 1, "services": [{"name": "S", "drives": [{"name": "Eigene", "url": "smb://srv/{user}", "personal": true}]}]}""",
        )
        graph.look.start()
        assertEquals(SignInAnswer.Done, runBlocking { graph.files.signIn(graph.files.services[0], "mia", "right".toCharArray()) })
        ActivityScenario.launch(SettingsActivity::class.java).use {
            waitFor("Display")
            compose.onNodeWithText("Display").performClick()
            waitFor("Dunkel")
            compose.onNodeWithText("Dunkel").performClick()
            assertEquals(Style.DARK, graph.look.current.value.style)
            compose.onNodeWithText("Konto").performClick()
            compose.onNodeWithText("Abmelden").performClick()
            waitFor("Abmelden?")
            compose.onNodeWithText("Das Tablet wird danach geleert.", substring = true).assertExists()
            compose.onNodeWithText("Abbrechen").performClick()
            assertEquals("mia", graph.files.session.value?.user)
            compose.onNodeWithText("Abmelden").performClick()
            waitFor("Abmelden?")
            compose.onNode(hasText("Abmelden") and hasAnyAncestor(isDialog())).performClick()
            val end = System.nanoTime() + 10_000_000_000
            while (graph.reset.status.value !is ResetState.Running || graph.files.session.value != null) {
                assertTrue("the tablet is emptied", System.nanoTime() < end)
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                Thread.sleep(20)
            }
            assertTrue("stored before the drive goes", "dark" in app.server.files["smb://srv/mia/.goldfish.json"]!!.decodeToString())
        }
    }
}
