package io.github.wi_wissen.goldfish

import android.graphics.Rect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import io.github.wi_wissen.goldfish.ui.NoticeSheet
import io.github.wi_wissen.goldfish.ui.NoticeApp
import io.github.wi_wissen.goldfish.ui.NoticeActions
import io.github.wi_wissen.goldfish.notices.Notice
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import io.github.wi_wissen.goldfish.capture.Side
import io.github.wi_wissen.goldfish.capture.TopPanel
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.controls.ControlsState
import io.github.wi_wissen.goldfish.kiosk.ScreenRule
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.TopSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w1280dp-h800dp-land-mdpi")
class TopPanelTest {
    @get:Rule val compose = createComposeRule()
    private val state = StartState(
        deviceName = "", files = true, user = "mia.muster", settings = true, blocks = setOf(Block.INTERNET, Block.WEBFILTER),
        controls = ControlsState(sound = 6, brightness = 0.7f, rotates = true, wifi = ControlsState.Wifi.INTERNET, battery = 82, charging = true),
    )

    @Composable
    private fun Page(side: Side, state: StartState = this.state, actions: StartActions = StartActions(), close: () -> Unit = {}) =
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) { TopSheet(true, side, state, actions, close) }

    @Test fun controls() = compose.bothLooks("panel-controls") { Page(Side.CONTROLS) }

    @Test fun notices() = compose.bothLooks("panel-notices-none") { Page(Side.NOTICES) }

    private val said = listOf(
        Notice("a", "chat", "Klasse 7b", "Anna: Das Arbeitsblatt für morgen liegt in „Meine Dateien“.", 2, listOf(Notice.Action(0, "Gelesen")), opens = true),
        Notice("b", "files", "Physik.pdf", "Wird geladen", 1, stays = true),
    )

    @Composable
    private fun Said(notices: List<Notice>, all: () -> Unit = {}) = Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        TopSheet(true, Side.NOTICES, state, StartActions(), {}) { NoticeSheet(notices, { NoticeApp(if (it == "chat") "Schulnachrichten" else "LocalSend", null) }, NoticeActions(), all) }
    }

    @Test fun noticesThere() = compose.bothLooks("panel-notices") { Said(said) }

    @Test
    fun `all can be removed, but not what is going on`() {
        var removed = 0
        var notices by mutableStateOf(said)
        compose.setContent { GuppyTheme { Said(notices) { removed++ } } }
        compose.onNodeWithText("Alle entfernen").performClick()
        assertEquals(1, removed)
        notices = said.drop(1)
        compose.onNodeWithText("Alle entfernen").assertDoesNotExist()
        compose.onNodeWithText("Physik.pdf", useUnmergedTree = true).assertExists()
        notices = emptyList()
        compose.onNodeWithText("Keine Benachrichtigungen").assertExists()
    }

    @Test @Config(qualifiers = "de-w360dp-h640dp-port-mdpi")
    fun onAPhone() = compose.bothLooks("panel-controls-phone") { Page(Side.CONTROLS, state.copy(blocks = Block.entries.toSet())) }

    @Test @Config(qualifiers = "de-w360dp-h640dp-port-mdpi")
    fun `many blocks leave the controls in sight, and explain themselves when touched`() {
        compose.setContent { GuppyTheme { Page(Side.CONTROLS, state.copy(blocks = Block.entries.toSet())) } }
        for (control in listOf("Helligkeit", "Ton")) compose.onNodeWithContentDescription(control).assertIsDisplayed()
        compose.onNodeWithText("Verbunden", useUnmergedTree = true).assertIsDisplayed()
        val sentence = "LocalSend sendet und empfängt nichts."
        compose.onNodeWithText(sentence, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("LocalSend gesperrt", useUnmergedTree = true).performClick()
        compose.onNodeWithText(sentence, useUnmergedTree = true).assertExists()
    }

    @Test
    fun `without the internet the filter says nothing that is not true`() {
        compose.setContent { GuppyTheme { Page(Side.CONTROLS) } }
        compose.onNodeWithText("Websites und Apps erreichen das Internet nicht.", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Webfilter auch an", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Nicht jede Website öffnet sich.", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `a tap beside it closes, one on it does not`() {
        var closed = 0
        compose.setContent { GuppyTheme { Page(Side.CONTROLS) { closed++ } } }
        compose.onNodeWithText("Von der Lehrkraft eingestellt", useUnmergedTree = true).performClick()
        assertEquals(0, closed)
        compose.onRoot().performTouchInput { click(Offset(200f, 600f)) }
        assertEquals(1, closed)
    }

    @Test
    fun `only certain apps - no way to the settings`() {
        compose.setContent { GuppyTheme { Page(Side.CONTROLS, state.copy(settings = false)) } }
        compose.onNodeWithContentDescription("Einstellungen").assertDoesNotExist()
    }

    @Test
    fun `not over the lock page, the teacher's screen or a reset`() {
        val free = ScreenRule()
        assertTrue(TopPanel.mayOpen(true, free, ResetState.Idle))
        assertTrue("only certain apps", TopPanel.mayOpen(true, free.copy(kiosk = setOf("a")), ResetState.Idle))
        assertFalse("Android's own is open", TopPanel.mayOpen(false, free, ResetState.Idle))
        assertFalse(TopPanel.mayOpen(true, free.copy(screenLocked = true), ResetState.Idle))
        assertFalse(TopPanel.mayOpen(true, free.copy(showing = true), ResetState.Idle))
        assertFalse(TopPanel.mayOpen(true, free.copy(covered = true), ResetState.Idle))
        assertFalse(TopPanel.mayOpen(true, free, ResetState.Running(null, 0, 7)))
    }

    @Test
    fun `the marks stand beside the clock and never under a camera`() {
        val clock = Rect(16, 0, 85, 48)
        assertEquals(Rect(93, 4, 193, 44), TopPanel.marksPlace(clock, emptyList(), 100, 40, 8))
        assertEquals("a notch far away", 93, TopPanel.marksPlace(clock, listOf(Rect(1184, 0, 1376, 96)), 100, 40, 8).left)
        assertEquals("a hole in the way", 168, TopPanel.marksPlace(clock, listOf(Rect(120, 0, 160, 60)), 100, 40, 8).left)
        assertEquals("two of them", 308, TopPanel.marksPlace(clock, listOf(Rect(250, 0, 300, 60), Rect(120, 0, 160, 60)), 100, 40, 8).left)
    }
}
