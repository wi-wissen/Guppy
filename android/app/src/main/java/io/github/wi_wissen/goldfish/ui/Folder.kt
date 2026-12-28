package io.github.wi_wissen.goldfish.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import io.github.wi_wissen.goldfish.config.HomeList
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The first four of [tiles] in small, on a ground in the shape of every icon. */
@Composable
internal fun FolderPicture(tiles: List<StartTile>, themed: Boolean, modifier: Modifier) {
    Column(modifier.background(MaterialTheme.colorScheme.iconGround, IconShape).padding(9.dp)) {
        tiles.take(4).chunked(2).forEach { row ->
            Row(Modifier.weight(1f)) {
                row.forEach { TilePicture(it, themed, Modifier.weight(1f).padding(1.5.dp).fillMaxSize(), plain = MaterialTheme.colorScheme.primaryContainer) }
                if (row.size < 2) Box(Modifier.weight(1f))
            }
        }
        if (tiles.size <= 2) Box(Modifier.weight(1f))
    }
}

/**
 * A folder grows out of its icon at the place [from], as in Launcher3: up to three by three apps, more on further
 * pages, below them the name. A touch beside it, back and home close it.
 */
@Composable
internal fun OpenFolder(folder: Place, from: Rect, closing: Boolean, state: StartState, actions: StartActions, helped: Boolean, close: () -> Unit, name: (@Composable () -> Unit)? = null, gone: () -> Unit) {
    val shown = remember { Animatable(0f) }
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    LaunchedEffect(closing) {
        shown.animateTo(if (closing) 0f else 1f, spec)
        if (closing) gone()
    }
    BackHandler(!closing, close)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (helped) focus.requestFocus() }
    val scrim = MaterialTheme.colorScheme.scrim
    val insets = WindowInsets.safeDrawing
    Box(
        Modifier.fillMaxSize().drawBehind { drawRect(scrim, alpha = SCRIM * shown.value.coerceIn(0f, 1f)) }.pointerInput(Unit) { detectTapGestures { close() } }
            .layout { measurable, constraints ->
                val left = insets.getLeft(this, layoutDirection) + EDGE.roundToPx()
                val top = insets.getTop(this) + EDGE.roundToPx()
                val right = constraints.maxWidth - insets.getRight(this, layoutDirection) - EDGE.roundToPx()
                val bottom = constraints.maxHeight - insets.getBottom(this) - EDGE.roundToPx()
                val page = measurable.measure(constraints.copy(0, (right - left).coerceAtLeast(0), 0, (bottom - top).coerceAtLeast(0)))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val x = (from.center.x - page.width / 2f).roundToInt().coerceIn(left, (right - page.width).coerceAtLeast(left))
                    val y = (from.center.y - page.height / 2f).roundToInt().coerceIn(top, (bottom - page.height).coerceAtLeast(top))
                    page.placeWithLayer(x, y) {
                        transformOrigin = TransformOrigin((from.center.x - x) / page.width, (from.center.y - y) / page.height)
                        scaleX = lerp(from.width / page.width, 1f, shown.value)
                        scaleY = scaleX
                        alpha = (shown.value * 3).coerceIn(0f, 1f)
                    }
                }
            },
    ) { Inside(folder, state, actions, Modifier.focusRequester(focus).insideOf(LocalArranger.current), name) }
}

@Composable
private fun Inside(folder: Place, state: StartState, actions: StartActions, modifier: Modifier, name: (@Composable () -> Unit)?) {
    val scale = LocalDensity.current.fontScale
    val cell = 108.dp * scale.coerceIn(1f, 1.7f)
    val line = with(LocalDensity.current) { MaterialTheme.typography.labelLarge.lineHeight.toDp() } * 2 + 60.dp + 24.dp
    BoxWithConstraints(
        modifier.semantics { paneTitle = folder.tile.label }.focusGroup()
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(28.dp)).pointerInput(Unit) { detectTapGestures { } },
    ) {
        val columns = ceil(sqrt(folder.inside.size.toFloat())).toInt().coerceIn(2, 3).coerceAtMost(((maxWidth - SIDE * 2) / cell).toInt().coerceAtLeast(1))
        val rows = ceil(folder.inside.size / columns.toFloat()).toInt().coerceIn(1, 3).coerceAtMost(((maxHeight - FOOT - SIDE) / line).toInt().coerceAtLeast(1))
        val pages = folder.inside.chunked(columns * rows)
        val pager = rememberPagerState { pages.size }
        Column(Modifier.width(cell * columns + SIDE * 2).padding(top = SIDE), horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalPager(pager, Modifier.height(line * rows)) { at ->
                val list = HomeList.Folder(folder.tile.label)
                // The others are before the first of this page, so a place of it counts them too.
                CellPage(pages[at], columns, 0.dp, Modifier.fillMaxSize().padding(horizontal = SIDE), rowHeight = line, list = list, skip = if (pager.currentPage == at) -at * columns * rows else null) {
                    Tile(it, state.themedIcons, MaterialTheme.colorScheme.onSurface, Color.Transparent, Modifier, actions, list)
                }
            }
            if (pages.size > 1) Dots(pager, MaterialTheme.colorScheme.onSurface, Color.Transparent)
            Box(Modifier.heightIn(min = FOOT), contentAlignment = Alignment.Center) {
                if (name != null) name() else Text(
                    folder.tile.label,
                    Modifier.padding(horizontal = 20.dp).semantics { heading() },
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private const val SCRIM = 0.2f
private val EDGE = 16.dp
private val SIDE: Dp = 16.dp
private val FOOT = 56.dp
