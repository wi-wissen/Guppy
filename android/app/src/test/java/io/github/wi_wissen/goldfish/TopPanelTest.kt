package io.github.wi_wissen.goldfish

import android.graphics.Rect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.wi_wissen.goldfish.bar.Bar
import io.github.wi_wissen.goldfish.bar.Side
import io.github.wi_wissen.goldfish.bar.TopPanel
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.Sign
import io.github.wi_wissen.goldfish.controls.ControlsState
import io.github.wi_wissen.goldfish.kiosk.ScreenRule
import io.github.wi_wissen.goldfish.notices.Notice
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.Marks
import io.github.wi_wissen.goldfish.ui.MarksPill
import io.github.wi_wissen.goldfish.ui.NOTE_HEIGHT
import io.github.wi_wissen.goldfish.ui.NoticeActions
import io.github.wi_wissen.goldfish.ui.NoticeApp
import io.github.wi_wissen.goldfish.ui.NoticeSheet
import io.github.wi_wissen.goldfish.ui.RaiseState
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.Tab
import io.github.wi_wissen.goldfish.ui.TopSheet
import io.github.wi_wissen.goldfish.ui.ViewedPill
import io.github.wi_wissen.goldfish.ui.besideCameras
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
    private val samples = Samples(ApplicationProvider.getApplicationContext())
    private val state = StartState(
        deviceName = "", files = true, user = "mia.muster", settings = true, blocks = setOf(Block.INTERNET, Block.WEBFILTER),
        controls = ControlsState(sound = 6, brightness = 0.7f, rotates = true, wifi = ControlsState.Wifi.INTERNET, battery = 82, charging = true),
    )

    @Composable
    private fun Page(side: Side, state: StartState = this.state, actions: StartActions = StartActions(), access: Boolean = true, close: () -> Unit = {}) =
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) { TopSheet(true, setOf(side), state, actions, close, 24.dp) { NoticeSheet(emptyList(), { NoticeApp("", null) }, NoticeActions(), { }, access) } }

    @Test fun controls() = compose.bothLooks("panel-controls") { Page(Side.CONTROLS) }

    @Test fun notices() = compose.bothLooks("panel-notices-none") { Page(Side.NOTICES) }

    private val said = listOf(
        Notice("a", "chat", "Klasse 7b", "Anna: Das Arbeitsblatt für morgen liegt in „Meine Dateien“.", 2, listOf(Notice.Action(0, "Gelesen")), opens = true),
        Notice("b", "files", "Physik.pdf", "Wird geladen", 1, stays = true),
    )

    @Composable
    private fun Said(notices: List<Notice>, all: () -> Unit = {}) = Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        TopSheet(true, setOf(Side.NOTICES), state, StartActions(), {}, 24.dp) { NoticeSheet(notices, samples::noticeApp, NoticeActions(), all) }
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
        assertTrue(TopPanel.mayOpen(true, free, ResetState.Idle, false))
        assertTrue("only certain apps", TopPanel.mayOpen(true, free.copy(kiosk = setOf("a")), ResetState.Idle, false))
        assertFalse("Android's own is open", TopPanel.mayOpen(false, free, ResetState.Idle, false))
        assertFalse(TopPanel.mayOpen(true, free.copy(screenLocked = true), ResetState.Idle, false))
        assertFalse(TopPanel.mayOpen(true, free.copy(showing = true), ResetState.Idle, false))
        assertFalse(TopPanel.mayOpen(true, free.copy(covered = true), ResetState.Idle, false))
        assertFalse(TopPanel.mayOpen(true, free, ResetState.Running(null, 0, 7), false))
        assertFalse("the start screen has it in its own page", TopPanel.mayOpen(true, free, ResetState.Idle, true))
    }

    @Test
    fun `the marks stand beside the clock and never under a camera`() {
        val clock = Rect(16, 0, 85, 48)
        fun place(vararg cameras: Rect) = TopPanel.marksPlace(Bar(2560, 48, clock, cameras.toList()), Rect(0, 0, 100, 40), 8)
        assertEquals(Rect(93, 4, 193, 44), place())
        assertEquals("a notch far away", 93, place(Rect(1184, 0, 1376, 96)).left)
        assertEquals("a hole in the way", 168, place(Rect(120, 0, 160, 60)).left)
        assertEquals("two of them", 308, place(Rect(250, 0, 300, 60), Rect(120, 0, 160, 60)).left)
    }

    @Test
    fun `where nobody knows the clock they stand in the middle, beside a camera there`() {
        fun place(vararg cameras: Rect) = TopPanel.marksPlace(Bar(1080, 48, null, cameras.toList()), Rect(0, 0, 100, 40), 8)
        assertEquals(Rect(490, 4, 590, 44), place())
        assertEquals(588, place(Rect(500, 0, 580, 90)).left)
    }

    @Test
    fun `the bar of the start screen leaves room for a camera in a corner`() {
        assertEquals(0 to 0, besideCameras(listOf(Rect(500, 0, 580, 90)), 1080))
        assertEquals(110 to 0, besideCameras(listOf(Rect(30, 10, 110, 90)), 1080))
        assertEquals(0 to 120, besideCameras(listOf(Rect(960, 0, 1040, 90)), 1080))
    }

    @Test
    fun `without the access the left side says it plainly`() {
        compose.setContent { GuppyTheme { Page(Side.NOTICES, access = false) } }
        compose.onNodeWithText("Auf diesem Gerät lassen sich keine Benachrichtigungen anzeigen. Der Zugriff darauf ist nicht eingeschaltet.").assertIsDisplayed()
    }

    @Test
    fun `raising a sign and taking it back`() {
        val signs = mutableListOf<Sign?>()
        var raise by mutableStateOf(RaiseState(connected = true))
        compose.setContent { GuppyTheme { Page(Side.CONTROLS, state.copy(raise = raise), StartActions(raise = { signs += it })) } }
        compose.onNodeWithText("Fertig").assertDoesNotExist()
        compose.onNodeWithText("Melden", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Fertig").performClick()
        raise = RaiseState(true, Sign.DONE)
        compose.onNodeWithText("Antippen zum Zurücknehmen", useUnmergedTree = true).performClick()
        assertEquals(listOf(Sign.DONE, null), signs)
        raise = RaiseState(connected = false)
        compose.onNodeWithText("Keine Lehrkraft verbunden", useUnmergedTree = true).performClick()
        assertEquals("nobody would see it", 2, signs.size)
        compose.onNodeWithText("Fertig").assertDoesNotExist()
    }

    @Test
    fun `only certain apps - whoever is signed in gets to their files, not to a page outside`() {
        var opened = ""
        val actions = StartActions(files = { opened += "files" }, signOut = { opened += "outside" })
        compose.setContent { GuppyTheme { Page(Side.CONTROLS, state.copy(settings = false, kiosk = true), actions) } }
        compose.onNodeWithText("Abmelden", useUnmergedTree = true).performClick()
        assertEquals("files", opened)
    }

    // --- Above another app, put together as the windows of TopPanel lie there

    private val blocks = setOf(Block.INTERNET, Block.LOCALSEND)

    /** An app with Android's own bar. The marks lie in it, below it hangs the tab, or the note. */
    @Composable
    private fun AnotherApp(marks: Marks = Marks(blocks, notices = true), watched: Boolean = false, open: Boolean = false) = Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val ink = MaterialTheme.colorScheme.onSurface
        Column(Modifier.padding(start = 120.dp, end = 120.dp, top = 80.dp), Arrangement.spacedBy(16.dp)) {
            Text("Licht und Schatten", color = ink, style = MaterialTheme.typography.headlineMedium)
            repeat(3) {
                Text("Licht breitet sich geradlinig aus. Trifft es auf einen Gegenstand, den es nicht durchdringt, entsteht dahinter ein Raum ohne direktes Licht: der Schatten. Je näher die Lichtquelle am Gegenstand ist, desto größer wird er.", color = ink, style = MaterialTheme.typography.bodyLarge)
            }
        }
        Row(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 24.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Text("09:41", Modifier.weight(1f), color = ink, style = MaterialTheme.typography.labelLarge)
            Icon(painterResource(R.drawable.ic_wifi), null, Modifier.size(16.dp), tint = ink)
            Icon(painterResource(R.drawable.ic_battery), null, Modifier.size(16.dp), tint = ink)
        }
        if (!open) Box(Modifier.align(Alignment.TopCenter).padding(top = 2.dp).size(TopPanel.marksWidth(marks.count, 1f).dp, 20.dp)) { MarksPill(marks) }
        if (open) TopSheet(true, TopPanel.BOTH, state.copy(blocks = blocks, raise = RaiseState(true)), StartActions(), {}, 24.dp + if (watched) NOTE_HEIGHT else 0.dp) { NoticeSheet(said, samples::noticeApp, NoticeActions(), { }) }
        if (watched) Box(Modifier.align(Alignment.TopCenter).padding(top = 24.dp)) { ViewedPill(false, null) { } }
        else if (!open) Box(Modifier.align(Alignment.TopCenter).padding(top = 24.dp)) { Tab { } }
    }

    @Test fun inAnApp() = compose.bothLooks("app-bar") { AnotherApp() }
    @Test fun inAnAppWatched() = compose.bothLooks("app-bar-watched") { AnotherApp(watched = true) }
    @Test fun inAnAppOpen() = compose.bothLooks("app-bar-quick-settings") { AnotherApp(watched = true, open = true) }
}
