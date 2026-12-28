package io.github.wi_wissen.goldfish.ui

import android.graphics.Rect
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.Sign
import io.github.wi_wissen.goldfish.controls.ControlsState

/** What the bar has to say at a glance: the blocks in force, the sign that is raised, and that there are notifications. */
data class Marks(val blocks: Set<Block> = emptySet(), val sign: Sign? = null, val notices: Boolean = false) {
    val count get() = blocks.size + (if (sign != null) 1 else 0) + (if (notices) 1 else 0)
}

/** How high Guppy's own bar is, 0 where Android's stands. */
internal val LocalBarHeight = compositionLocalOf { 0.dp }

/** "Fernansicht aktiv" with the space around it, see [ViewedPill]. */
internal val NOTE_HEIGHT = 44.dp
private val NOTE_WIDTH = 190.dp

/** The note stands in the middle of the bar, or below a camera that is there. */
@Composable
internal fun barHeight(watched: Boolean): Dp {
    val camera = with(LocalDensity.current) { WindowInsets.displayCutout.getTop(this).toDp() }
    return if (watched) camera + NOTE_HEIGHT else maxOf(camera, NOTE_HEIGHT)
}

/**
 * The bar of the start screen, in the place of Android's, which is hidden there: time and date, tablet and person, what is in
 * force, Wi-Fi and battery. "Fernansicht aktiv" is a window of its own above every app and lies in the middle. A tap opens
 * notifications and quick settings.
 */
@Composable
internal fun StartBar(state: StartState, ink: Color, veil: Color, modifier: Modifier, open: () -> Unit) {
    val label = stringResource(R.string.panel_open)
    val view = LocalView.current
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth().height(LocalBarHeight.current).clickable(onClickLabel = label, role = Role.Button, onClick = open)) {
        val phone = isPhone()
        val wide = maxWidth >= 1000.dp
        val (left, right) = besideCameras(view.rootWindowInsets?.displayCutout?.boundingRects.orEmpty(), constraints.maxWidth)
        val edge = if (phone) 20.dp else 24.dp
        Row(
            Modifier.fillMaxWidth().height(NOTE_HEIGHT).padding(start = maxOf(edge, with(density) { left.toDp() } + 4.dp), end = maxOf(edge, with(density) { right.toDp() } + 4.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val style = if (phone) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall
            Row(Modifier.weight(1f).softVeil(veil), Arrangement.spacedBy(if (phone) 8.dp else 16.dp), Alignment.CenterVertically) {
                Text(state.time, color = ink, style = style, maxLines = 1)
                if (wide && state.date != null) Text(state.date, color = ink, style = style, maxLines = 1)
                // On a phone the card right below says who and where, and there is no room for both.
                if (!phone) Text("${state.deviceName} · ${state.who()}", Modifier.weight(1f, fill = false), color = ink, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (state.watched) Spacer(Modifier.width(if (phone) NOTE_WIDTH - 16.dp else NOTE_WIDTH + 16.dp))
            Row(Modifier.weight(1f), Arrangement.End, Alignment.CenterVertically) {
                Row(Modifier.softVeil(veil), Arrangement.spacedBy(if (phone) 6.dp else 10.dp), Alignment.CenterVertically) {
                    // The note has the sign already.
                    MarkIcons(Marks(state.blocks, state.raise?.raised.takeIf { !state.watched }, state.hasNotices), ink, if (phone) 16.dp else 20.dp, most = if (!phone) Int.MAX_VALUE else if (state.watched) 1 else 4)
                    Icon(painterResource(R.drawable.ic_wifi), stringResource(R.string.controls_wifi) + ": " + wifiText(state.controls.wifi), Modifier.size(if (phone) 16.dp else 20.dp), tint = ink.copy(alpha = if (state.controls.wifi == ControlsState.Wifi.INTERNET) 1f else 0.4f))
                    state.controls.battery?.let { battery ->
                        val percent = stringResource(R.string.controls_percent, battery)
                        val said = stringResource(R.string.quick_battery, percent)
                        Icon(painterResource(R.drawable.ic_battery), said, Modifier.size(if (phone) 16.dp else 20.dp), tint = ink)
                        if (!(phone && state.watched)) Text(percent, Modifier.clearAndSetSemantics { }, color = ink, style = style, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** One picture for each, or, where there are more than [most], a lock with the number of blocks. */
@Composable
private fun MarkIcons(marks: Marks, ink: Color, size: Dp, most: Int = Int.MAX_VALUE) {
    if (marks.notices) Icon(Icons.Filled.Notifications, stringResource(R.string.panel_new), Modifier.size(size), tint = ink)
    marks.sign?.let { Icon(painterResource(it.icon()), it.label(), Modifier.size(size), tint = ink) }
    if (marks.blocks.size <= most) {
        marks.blocks.sorted().forEach { Icon(painterResource(it.icon()), stringResource(it.text()), Modifier.size(size), tint = ink) }
    } else {
        val said = stringResource(R.string.panel_blocks, marks.blocks.size)
        Row(Modifier.semantics(mergeDescendants = true) { contentDescription = said }, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Lock, null, Modifier.size(size), tint = ink)
            Text(marks.blocks.size.toString(), color = ink, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** How much cameras near the left and the right corner take of a bar that is [width] wide. One in the middle is in nobody's way. */
internal fun besideCameras(cameras: List<Rect>, width: Int): Pair<Int, Int> {
    val atTop = cameras.filter { it.top <= 0 || it.bottom < width / 4 }
    return (atTop.filter { it.centerX() < width / 3 }.maxOfOrNull { it.right } ?: 0) to (atTop.filter { it.centerX() > width * 2 / 3 }.maxOfOrNull { width - it.left } ?: 0)
}

/** In Android's bar, above every app. On a ground of its own, because nobody knows the colours below. */
@Composable
internal fun MarksPill(marks: Marks) = Row(
    Modifier.fillMaxSize().background(Brand.Navy, CircleShape).padding(horizontal = 6.dp),
    Arrangement.SpaceEvenly,
    Alignment.CenterVertically,
) { MarkIcons(marks, Color.White, 15.dp) }

/** Hangs below Android's bar where that hears no finger. As small as a finger can hit it: it covers the app. */
@Composable
internal fun Tab(open: () -> Unit) {
    val label = stringResource(R.string.panel_open)
    Box(
        Modifier.size(72.dp, 20.dp).clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)).background(Brand.Navy.copy(alpha = 0.85f))
            .clickable(role = Role.Button, onClick = open).semantics { contentDescription = label }
            .draggable(rememberDraggableState { }, Orientation.Vertical, onDragStarted = { open() }),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(20.dp), tint = Color.White) }
}
