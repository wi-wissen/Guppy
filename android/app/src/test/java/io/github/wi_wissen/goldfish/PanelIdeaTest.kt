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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.controls.ControlsState
import io.github.wi_wissen.goldfish.ui.FileRow
import io.github.wi_wissen.goldfish.ui.FolderActions
import io.github.wi_wissen.goldfish.ui.FolderScreen
import io.github.wi_wissen.goldfish.ui.FolderState
import io.github.wi_wissen.goldfish.ui.QuickSettings
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.StartTile
import io.github.wi_wissen.goldfish.ui.TilePicture
import io.github.wi_wissen.goldfish.ui.icon
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures of an idea: Guppy's own panel above an app. Android's bar is drawn here. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w1280dp-h800dp-land-xhdpi")
class PanelIdeaTest {
    @get:Rule val compose = createComposeRule()
    private val samples = Samples(ApplicationProvider.getApplicationContext())
    private val blocks = listOf(Block.INTERNET, Block.WEBFILTER)
    private val state = StartState(
        deviceName = "r204-07", date = "Montag, 28. Dezember", time = "09:41", files = true, settings = true, user = "mia.muster",
        apps = samples.tiles, bookmarks = samples.pages, controls = ControlsState(sound = 6, brightness = 0.7f, rotates = true, wifi = ControlsState.Wifi.INTERNET, battery = 82, charging = true),
    )

    @Composable
    private fun Words(text: String, color: Color) = Text(text, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium)

    @Composable
    private fun RowScope.Bar(color: Color) {
        Words("09:41", color)
        blocks.forEach { Icon(painterResource(it.icon()), null, Modifier.size(16.dp), tint = color) }
        Spacer(Modifier.weight(1f))
        Icon(painterResource(R.drawable.ic_wifi), null, Modifier.size(16.dp), tint = color)
        Icon(painterResource(R.drawable.ic_battery), null, Modifier.size(16.dp), tint = color)
        Words("82 %", color)
    }

    @Composable
    private fun Sheet(content: @Composable () -> Unit) =
        Surface(Modifier.widthIn(max = 440.dp).fillMaxWidth().semantics { paneTitle = "Guppy" }, color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(32.dp)) { content() }

    @Composable
    private fun Notices() = Sheet {
        Column(Modifier.padding(14.dp), Arrangement.spacedBy(8.dp)) {
            Notice(samples.tiles.first { it.label == "LocalSend" }, "vor 2 min", "r204-03 möchte eine Datei senden", "Versuchsprotokoll.pdf, 1,2 MB")
            Notice(samples.tiles.first { it.label == "AnkiDroid" }, "08:55", "24 Karten sind fällig", "Vokabeln Unité 3")
            Row(Modifier.fillMaxWidth(), Arrangement.End) { TextButton({}) { Text("Alle entfernen") } }
        }
    }

    @Composable
    private fun Notice(app: StartTile, time: String, title: String, text: String) = Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(24.dp)) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(14.dp)) {
            TilePicture(app, false, Modifier.size(40.dp))
            Column {
                Text("${app.label} · $time", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    @Composable
    private fun Quick() = Sheet {
        Column {
            Surface(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp).fillMaxWidth(), color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
                    Text("Von der Lehrkraft eingestellt", style = MaterialTheme.typography.labelMedium)
                    Mark(Block.INTERNET, "Internet gesperrt", "Websites und Apps erreichen das Internet nicht.")
                    Mark(Block.WEBFILTER, "Webfilter an", "Nur freigegebene Websites öffnen sich.")
                }
            }
            QuickSettings(state, StartActions()) { }
        }
    }

    @Composable
    private fun Mark(block: Block, title: String, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(block.icon()), null, Modifier.size(22.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }

    private fun idea(name: String, side: Alignment, sheet: @Composable () -> Unit) = compose.bothLooks(name) {
        val rows = listOf(FileRow("a", "Physik", true, "18.12.2026, 10:12"), FileRow("b", "Aufsatz.odt", false, "24 kB · 20.12.2026, 09:30"), FileRow("c", "Plakat.pdf", false, "1,8 MB · 21.12.2026, 11:05"))
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            Column {
                Spacer(Modifier.height(28.dp))
                FolderScreen(FolderState("Eigene Dateien", "mia.muster", rows), object : FolderActions {})
            }
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f)))
            Row(Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Bar(Color.White) }
            Box(Modifier.align(side).padding(top = 36.dp, start = 8.dp, end = 8.dp)) { sheet() }
        }
    }

    @Test fun left() = idea("panel-left", Alignment.TopStart) { Notices() }
    @Test fun right() = idea("panel-right", Alignment.TopEnd) { Quick() }

    @Test @Config(qualifiers = "de-w411dp-h914dp-port-xhdpi")
    fun phoneLeft() = idea("panel-phone-left", Alignment.TopStart) { Notices() }

    @Test @Config(qualifiers = "de-w411dp-h914dp-port-xhdpi")
    fun phoneRight() = idea("panel-phone-right", Alignment.TopEnd) { Quick() }
}
