package io.github.wi_wissen.goldfish

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.look.Look
import io.github.wi_wissen.goldfish.look.Pictures
import io.github.wi_wissen.goldfish.ui.FileRow
import io.github.wi_wissen.goldfish.ui.FolderActions
import io.github.wi_wissen.goldfish.ui.FolderScreen
import io.github.wi_wissen.goldfish.ui.FolderState
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.StartScreen
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.icon
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures of an idea. The bar is drawn here, it is not Android's. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w1280dp-h800dp-land-xhdpi")
class StatusBarIdeaTest {
    @get:Rule val compose = createComposeRule()
    private val samples = Samples(ApplicationProvider.getApplicationContext())
    private val pictures = Pictures(ApplicationProvider.getApplicationContext())
    private val blocks = setOf(Block.INTERNET, Block.WEBFILTER)
    private val start = StartState(
        deviceName = "r204-07", date = "Montag, 28. Dezember", time = "09:41", files = true, settings = true, user = "mia.muster", blocks = blocks,
        apps = samples.tiles, bookmarks = samples.pages, ownQuickSettings = true,
    )

    private fun Modifier.bar() = fillMaxWidth().height(28.dp).padding(horizontal = 20.dp)

    @Composable
    private fun RowScope.Marks(color: Color) = blocks.sorted().forEach { Icon(painterResource(it.icon()), null, Modifier.size(16.dp), tint = color) }

    @Composable
    private fun Words(text: String, color: Color) = Text(text, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium)

    @Composable
    private fun RowScope.Right(color: Color) {
        Icon(painterResource(R.drawable.ic_wifi), null, Modifier.size(16.dp), tint = color)
        Icon(painterResource(R.drawable.ic_battery), null, Modifier.size(16.dp), tint = color)
        Words("82 %", color)
    }

    /** As Android has it: time and signs on the left, the state on the right. */
    @Composable
    private fun AndroidBar(color: Color) = Row(Modifier.bar(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Words("09:41", color)
        Marks(color)
        Spacer(Modifier.weight(1f))
        Right(color)
    }

    @Composable
    private fun OwnBar(color: Color) = Row(Modifier.bar(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Words("mia.muster · r204-07", color)
        Marks(color)
        Spacer(Modifier.weight(1f))
        Words("09:41", color)
        Right(color)
    }

    private fun idea(name: String, state: StartState, bar: @Composable (Color) -> Unit) = compose.bothLooks(name) {
        val dark = MaterialTheme.colorScheme.surface.red < 0.5f
        val backdrop = pictures.backdrop(Look().picture, dark)
        Box(Modifier.fillMaxSize()) {
            StartScreen(state.copy(backdrop = backdrop), StartActions(), helped = false)
            bar(if (dark) Color.White else Color.Black)
        }
    }

    @Test fun today() = idea("statusbar-0-today", start) { color ->
        Row(Modifier.bar(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Words("09:41", color)
            Spacer(Modifier.weight(1f))
            Right(color)
        }
    }

    @Test fun marksInAndroidsBar() = idea("statusbar-a", start.copy(marksAbove = true)) { AndroidBar(it) }

    @Test fun ownBar() = idea("statusbar-b", start.copy(marksAbove = true, whoAbove = true)) { OwnBar(it) }

    @Test fun marksInAnApp() = compose.bothLooks("statusbar-a-app") {
        val rows = listOf(FileRow("a", "Physik", true, "18.12.2026, 10:12"), FileRow("b", "Aufsatz.odt", false, "24 kB · 20.12.2026, 09:30"), FileRow("c", "Plakat.pdf", false, "1,8 MB · 21.12.2026, 11:05"))
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            AndroidBar(MaterialTheme.colorScheme.onSurface)
            FolderScreen(FolderState("Eigene Dateien", "mia.muster", rows), object : FolderActions {})
        }
    }
}
