package io.github.wi_wissen.goldfish

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wi_wissen.goldfish.ui.AppIconView
import io.github.wi_wissen.goldfish.ui.CookieShape
import io.github.wi_wissen.goldfish.ui.IconShape
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.StartTile

// Drafts of the start screen to choose from. Pictures only: nothing here reacts, and nothing of it is in the app.

/** An icon of the start screen: an app, a page of the school, or a place of Guppy with [symbol]. */
internal class Draft(val tile: StartTile, val symbol: Int? = null) {
    constructor(label: String, symbol: Int) : this(StartTile("", label, null), symbol)
}

/**
 * A: as Android's launcher on a tablet. The measures are those of the grid "6_by_5" for tablets in Launcher3,
 * res/xml/device_profiles.xml: 6 columns, 5 rows, 6 icons in the dock, icons of 60 dp, names of 14 sp, margins of 120 dp
 * in landscape and 54 dp in portrait, the dock 40 and 76 dp above the edge.
 */
@Composable
internal fun HomeA(state: StartState, places: List<Draft>, dock: List<Draft>, bars: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val wide = maxWidth > maxHeight
    val margin = if (wide) 120.dp else 54.dp
    Tones()
    Column(Modifier.fillMaxSize()) {
        bars()
        Glance(state, Modifier.padding(start = margin + if (wide) 24.dp else 8.dp, top = 28.dp))
        Spacer(Modifier.weight(1f))
        // A row keeps its columns also when it is not full, as in every launcher.
        places.chunked(COLUMNS).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = margin).padding(bottom = if (wide) 16.dp else 40.dp)) {
                row.forEach { Cell(it, state.themedIcons, Modifier.weight(1f)) }
                repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        // Page dots stand here as soon as there is a second page.
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = margin).padding(top = 4.dp, bottom = if (wide) 40.dp else 76.dp)) {
            val before = (COLUMNS - dock.size) / 2f
            if (before > 0) Spacer(Modifier.weight(before))
            dock.forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { DraftIcon(it, state.themedIcons, Modifier.size(60.dp)) } }
            if (before > 0) Spacer(Modifier.weight(before))
        }
    }
    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp).size(if (wide) 220.dp else 140.dp, 4.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), CircleShape))
}

/** All apps, after swiping up: search on top, below it everything by name. The same measures as above. */
@Composable
internal fun AllApps(state: StartState, places: List<Draft>, bars: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val wide = maxWidth > maxHeight
    Tones()
    Column(Modifier.fillMaxSize()) {
        bars()
        Surface(
            Modifier.padding(start = if (wide) 88.dp else 24.dp, end = if (wide) 88.dp else 24.dp, top = 24.dp).fillMaxSize(),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.padding(top = 14.dp).size(32.dp, 4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), CircleShape))
                Row(
                    Modifier.padding(top = 20.dp, bottom = 28.dp).width(480.dp).height(56.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape).padding(horizontal = 20.dp),
                    Arrangement.spacedBy(16.dp),
                    Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Apps suchen", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                }
                places.sortedBy { it.tile.label.lowercase() }.chunked(COLUMNS).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp).padding(bottom = 28.dp)) {
                        row.forEach { Cell(it, state.themedIcons, Modifier.weight(1f)) }
                        repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** The date, below it who and where, as Android's glance area at the same place. */
@Composable
private fun Glance(state: StartState, modifier: Modifier) = Row(modifier, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
    Fish(52)
    Column {
        Text(state.date, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall)
        Text("${state.user ?: "Gast"}  ·  ${state.deviceName}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    }
}

/** B: as before the redesign. A plain surface, name and clock on top, the apps from the top left. */
@Composable
internal fun HomeB(state: StartState, places: List<Draft>, bars: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val wide = maxWidth > maxHeight
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
        bars()
        Row(Modifier.fillMaxWidth().padding(horizontal = 40.dp).padding(top = 20.dp, bottom = 24.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
            Fish(64)
            Column(Modifier.weight(1f)) {
                Text(state.user ?: "Gast", style = MaterialTheme.typography.headlineMedium)
                Text(state.deviceName, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(state.time, style = MaterialTheme.typography.displaySmall)
                Text(state.date, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
            }
        }
        val columns = if (wide) 8 else 5
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            Arrangement.spacedBy(28.dp),
        ) {
            places.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { Cell(it, state.themedIcons, Modifier.weight(1f), 68) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun Fish(size: Int) = Box(Modifier.size(size.dp).background(MaterialTheme.colorScheme.secondaryContainer, CookieShape()), contentAlignment = Alignment.Center) {
    Image(painterResource(if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) R.drawable.mark_dark else R.drawable.mark), null, Modifier.size((size * 0.66f).dp))
}

@Composable
private fun Cell(place: Draft, themed: Boolean, modifier: Modifier, icon: Int = 60) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    DraftIcon(place, themed, Modifier.size(icon.dp))
    Text(
        place.tile.label,
        Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp),
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun DraftIcon(place: Draft, themed: Boolean, modifier: Modifier) {
    if (place.symbol == null) return AppIconView(place.tile, themed, modifier)
    Box(modifier.background(MaterialTheme.colorScheme.primary, IconShape), contentAlignment = Alignment.Center) {
        Icon(painterResource(place.symbol), null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.onPrimary)
    }
}

/** A calm wallpaper: a few of Material's shapes at the edges, in the tones of the theme. */
@Composable
private fun Tones() {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(colors.surfaceContainerHigh, colors.surface))))
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val one = colors.primaryContainer.copy(alpha = if (dark) 0.45f else 0.6f)
        val two = colors.tertiaryContainer.copy(alpha = if (dark) 0.35f else 0.5f)
        val three = colors.secondaryContainer.copy(alpha = if (dark) 0.5f else 0.7f)
        val side = maxOf(maxWidth, maxHeight)
        Box(Modifier.offset(maxWidth - side * 0.36f, -side * 0.16f).size(side * 0.52f).background(one, CookieShape(0.07f, 9)))
        Canvas(Modifier.fillMaxSize()) { drawCircle(two, side.toPx() * 0.085f, androidx.compose.ui.geometry.Offset(size.width * 0.64f, size.height * 0.17f)) }
        Box(Modifier.offset(-side * 0.14f, maxHeight - side * 0.24f).size(side * 0.5f).clip(CookieShape(0.12f, 4)).background(three))
    }
}

/** The status bar of Android, which these pictures cannot show themselves. */
@Composable
internal fun StatusBar(time: String, color: Color = MaterialTheme.colorScheme.onSurface) = Row(
    Modifier.fillMaxWidth().height(32.dp).padding(horizontal = 24.dp),
    Arrangement.spacedBy(8.dp),
    Alignment.CenterVertically,
) {
    Text(time, Modifier.weight(1f), color = color, style = MaterialTheme.typography.labelLarge)
    Icon(painterResource(R.drawable.ic_wifi), null, Modifier.size(16.dp), tint = color)
    Icon(painterResource(R.drawable.ic_battery), null, Modifier.size(16.dp), tint = color)
    Text("82 %", color = color, style = MaterialTheme.typography.labelLarge)
}

/** Our quick settings in the form of Android 16: two sliders and tiles, those in use filled. */
@Composable
internal fun QuickPanel(state: StartState) = Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f))) {
    StatusBar(state.time, Color.White)
    Surface(
        Modifier.align(Alignment.TopEnd).padding(top = 40.dp, end = 24.dp).width(440.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(32.dp),
    ) {
        Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp)) {
            Slide(R.drawable.ic_light, 0.7f)
            Slide(R.drawable.ic_sound, 0.4f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickTile(R.drawable.ic_wifi, "WLAN", "Verbunden", true, Modifier.weight(1f))
                QuickTile(R.drawable.ic_rotation, "Automatisch drehen", "An", true, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickTile(R.drawable.ic_dark, "Dunkles Design", "Aus", false, Modifier.weight(1f))
                QuickTile(R.drawable.ic_person, state.user ?: "Gast", "Abmelden", false, Modifier.weight(1f))
            }
            Row(Modifier.padding(top = 4.dp, start = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text("Akku 82 %", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_settings), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Slide(icon: Int, value: Float) = Row(Modifier.fillMaxWidth().height(56.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.weight(value).height(48.dp).background(MaterialTheme.colorScheme.primary, shape).padding(start = 14.dp), contentAlignment = Alignment.CenterStart) {
        Icon(painterResource(icon), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimary)
    }
    Box(Modifier.width(4.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary, CircleShape))
    Box(Modifier.weight(1 - value).height(48.dp).background(MaterialTheme.colorScheme.secondaryContainer, shape))
}

@Composable
private fun QuickTile(icon: Int, title: String, text: String, on: Boolean, modifier: Modifier) = Row(
    modifier.height(72.dp).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(if (on) 24.dp else 36.dp)).padding(horizontal = 18.dp),
    Arrangement.spacedBy(14.dp),
    Alignment.CenterVertically,
) {
    val color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Icon(painterResource(icon), null, Modifier.size(24.dp), tint = color)
    Column {
        Text(title, color = color, maxLines = 2, lineHeight = 18.sp, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        Text(text, color = color.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
    }
}

private const val COLUMNS = 6
