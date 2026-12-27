package io.github.wi_wissen.goldfish.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import io.github.wi_wissen.goldfish.config.HomeList
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Icons in rows from the left, each row as high as its highest icon with its name. While somebody arranges, they glide
 * to their new places, and the page says where its places are. [fromBottom]: the last row ends at the lower edge.
 */
@Composable
internal fun CellPage(
    places: List<Place>, columns: Int, gap: Dp, modifier: Modifier = Modifier, centered: Boolean = false, rowHeight: Dp? = null, fromBottom: Boolean = false,
    /** With so many icons in front that belong to another list. Null: not the page of it that counts now. */
    list: HomeList? = null, skip: Int? = 0,
    tile: @Composable (Place) -> Unit,
) {
    val arranger = LocalArranger.current
    val scope = rememberCoroutineScope()
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
    val glides = remember { HashMap<Any, Glide>() }
    val measured = remember { Measured() }
    val keys = places.map { it.piece?.key ?: "own ${it.tile.label}" }
    Layout(
        { places.forEachIndexed { at, place -> key(keys[at]) { tile(place) } } },
        if (arranger == null || list == null || skip == null) modifier else modifier.onGloballyPositioned {
            measured.origin = it.positionInWindow()
            arranger.cells[list] = Cells(measured.origin, columns, it.size.width / columns.toFloat(), measured.rows, measured.bottom, measured.icon, skip)
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth / columns.toFloat()
        val tiles = measurables.map { it.measure(Constraints.fixedWidth(width.roundToInt())) }
        val tops = ArrayList<Float>()
        var bottom = 0f
        tiles.chunked(columns).forEach { row ->
            tops += bottom
            bottom += (rowHeight?.toPx() ?: row.maxOf { it.height }.toFloat()) + gap.toPx()
        }
        val height = bottom.roundToInt().coerceIn(constraints.minHeight, constraints.maxHeight)
        val above = if (fromBottom) (height - bottom).coerceAtLeast(0f) else 0f
        tops.replaceAll { it + above }
        measured.rows = tops
        measured.bottom = bottom + above
        measured.icon = ICON_SIZE.toPx()
        layout(constraints.maxWidth, height) {
            if (arranger != null) glides.keys.retainAll(keys.toSet())
            tiles.forEachIndexed { at, placed ->
                val inRow = (tiles.size - at / columns * columns).coerceAtMost(columns)
                val beside = if (centered) (columns - inRow) / 2f else 0f
                val place = IntOffset(((at % columns + beside) * width).roundToInt(), tops[at / columns].roundToInt())
                val seen = if (arranger == null) place else {
                    // Let go somewhere else: it comes from the finger.
                    val from = arranger.landing?.takeIf { it.first == keys[at] }?.let { arranger.landing = null; (it.second - measured.origin - Offset(width / 2, measured.icon / 2)).round() }
                    glides.getOrPut(keys[at]) { Glide(scope, spec) }.on(place, from)
                }
                placed.place(seen)
            }
        }
    }
}


private class Measured {
    var origin = Offset.Zero
    var rows: List<Float> = emptyList()
    var bottom = 0f
    var icon = 0f
}

/** The way of one icon to its place. */
private class Glide(private val scope: CoroutineScope, private val spec: AnimationSpec<IntOffset>) {
    private var to: IntOffset? = null
    private var way: Job? = null

    /** On its way. Null: it stands where it belongs. */
    private var seen by mutableStateOf<IntOffset?>(null)

    fun on(place: IntOffset, from: IntOffset?): IntOffset {
        val before = to
        to = place
        val now = seen // read in any case, so that the next step of the motion places it anew
        if (from == null && (before == place || before == null)) return now ?: place
        val start = from ?: now ?: before ?: place
        way?.cancel()
        way = scope.launch {
            Animatable(start, IntOffset.VectorConverter).animateTo(place, spec) { seen = value }
            seen = null
        }
        return start
    }
}

internal val ICON_SIZE = 60.dp
