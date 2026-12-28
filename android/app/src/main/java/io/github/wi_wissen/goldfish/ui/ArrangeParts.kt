package io.github.wi_wissen.goldfish.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeList
import io.github.wi_wissen.goldfish.config.dissolve
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

// What the start screen has in addition while an admin arranges it, see Arranger.

/** For the page as a whole. */
internal fun Modifier.arranging(arranger: Arranger, drawer: Drawer): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    arranger.allAppsOpen = { drawer.isOpen }
    arranger.closeAllApps = drawer::close
    LaunchedEffect(arranger.message) {
        arranger.message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        arranger.message = null
    }
    onGloballyPositioned { arranger.screen = it.boundsInWindow() }.lifts(arranger) { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
}

internal fun Modifier.dockOf(arranger: Arranger?): Modifier = if (arranger == null) this else onGloballyPositioned { arranger.dock = it.boundsInWindow() }
internal fun Modifier.insideOf(arranger: Arranger?): Modifier = if (arranger == null) this else onGloballyPositioned { arranger.inside = it.boundsInWindow() }

/** The pages while somebody arranges: broken as this screen does it, and turned at the edge while something is dragged. */
@Composable
internal fun ArrangedPages(arranger: Arranger, pager: PagerState, firstRoom: Int, room: Int) {
    LaunchedEffect(arranger, firstRoom, room) { arranger.fit(firstRoom, room) }
    LaunchedEffect(arranger, pager) { snapshotFlow { pager.currentPage }.collect { arranger.page = it } }
    val edge = arranger.edge
    LaunchedEffect(arranger, pager, edge) {
        while (edge != 0) {
            delay(Arranger.NEXT_PAGE_MS)
            val next = pager.currentPage + edge
            if (next !in 0 until pager.pageCount) break
            pager.animateScrollToPage(next)
            arranger.page = next
            arranger.drag?.let { arranger.move(it.at) }
        }
    }
    val goTo = arranger.goTo
    LaunchedEffect(goTo, pager.pageCount) {
        if (goTo == null || goTo >= pager.pageCount) return@LaunchedEffect
        pager.animateScrollToPage(goTo)
        arranger.goTo = null
    }
}

/** The icon on its way with the finger, a little larger than the others. */
@Composable
internal fun UnderFinger(arranger: Arranger, themed: Boolean) {
    val drag = arranger.drag ?: return
    val tile = arranger.tile(drag.piece) ?: return
    Box(
        Modifier.offset {
            val at = drag.at - arranger.screen.topLeft
            val half = ICON_SIZE.toPx() / 2
            IntOffset((at.x - half).roundToInt(), (at.y - half).roundToInt())
        }.clearAndSetSemantics { }.graphicsLayer { scaleX = LARGER; scaleY = LARGER },
    ) { AppIconView(tile, themed, Modifier.size(ICON_SIZE)) }
}

private const val LARGER = 1.1f

/** An icon that can be lifted. A touch opens a folder, and otherwise the menu, which is the way without dragging. */
@Composable
internal fun Liftable(place: Place, list: HomeList?, arranger: Arranger, modifier: Modifier, icon: @Composable (open: () -> Unit) -> Unit) {
    val piece = place.piece ?: return Box(modifier) { icon { } }
    val spot = Spot(list, piece)
    DisposableEffect(spot) { onDispose { arranger.spots.remove(spot) } }
    val more = stringResource(R.string.arrange_more)
    val dragged = arranger.drag?.let { it.piece.key == piece.key && list != null } == true
    val target = (arranger.drag?.target as? Drop.Onto)?.piece?.key == piece.key && list is HomeList.Page
    val mark = MaterialTheme.colorScheme.primary
    Box(
        modifier.onGloballyPositioned { arranger.spots[spot] = it.boundsInWindow() }
            // The folder that comes into being, or takes it in.
            .drawBehind { if (target) drawCircle(mark, ICON_SIZE.toPx() * 0.72f, center.copy(y = ICON_SIZE.toPx() / 2), alpha = 0.5f) }
            .alpha(if (dragged) 0f else 1f)
            .semantics { customActions = listOf(CustomAccessibilityAction(more) { arranger.menu = spot; true }) },
    ) {
        icon { if (piece.isFolder) place.open() else arranger.menu = spot }
        if (arranger.menu == spot) PieceMenu(spot, arranger)
    }
}

@Composable
private fun PieceMenu(spot: Spot, arranger: Arranger) {
    var step by remember { mutableStateOf(Step.FIRST) }
    val (list, piece) = spot
    val layout = arranger.layout

    @Composable
    fun entry(text: Int, icon: Int? = null, action: () -> Unit) = PressEntry(stringResource(text), icon?.let { painterResource(it) }, tinted = true, onClick = action)

    /** Only what is possible. */
    @Composable
    fun put(text: Int, to: Drop) = entry(text) { arranger.put(piece, to) }.takeIf { layout.drop(piece, to, "")?.let { it != layout } == true }
    val at = (list as? HomeList.Page)?.at
    val entries = when (step) {
        Step.FIRST -> listOfNotNull(
            if (list == null && !arranger.isPlaced(piece)) entry(R.string.arrange_add, R.drawable.ic_apps) { arranger.add(piece) } else null,
            if (piece.isFolder) entry(R.string.arrange_rename, R.drawable.ic_folder) { arranger.openFolder = piece.name } else null,
            if (list != null) entry(R.string.arrange_move, R.drawable.ic_apps) { step = Step.MOVE; arranger.menu = spot } else null,
            if (!piece.isFolder) entry(R.string.arrange_to_folder, R.drawable.ic_folder) { step = Step.FOLDER; arranger.menu = spot } else null,
            if (piece.isFolder) entry(R.string.arrange_dissolve) { arranger.change(layout.dissolve(piece.name)) } else null,
            if (list != null || arranger.isPlaced(piece)) entry(R.string.arrange_away) { arranger.put(piece, Drop.Away) } else null,
        )
        Step.MOVE -> listOfNotNull(
            list?.let { layout.shift(piece, it, -1, arranger::isHere) }?.let { next -> entry(R.string.arrange_forward) { arranger.change(next) } },
            list?.let { layout.shift(piece, it, 1, arranger::isHere) }?.let { next -> entry(R.string.arrange_back) { arranger.change(next) } },
            if (at != null && at > 0) put(R.string.arrange_page_before, Drop.Into(HomeList.Page(at - 1), null)) else null,
            if (at != null && (at < layout.pages.lastIndex || arranger.here(list).size > 1)) put(R.string.arrange_page_after, Drop.Into(HomeList.Page(at + 1), null)) else null,
            if (at == null) put(R.string.arrange_to_page, Drop.Into(HomeList.Page(arranger.page), null)) else null,
            if (!piece.isFolder && list != HomeList.Dock) put(R.string.arrange_to_dock, Drop.Into(HomeList.Dock, null)) else null,
        )
        Step.FOLDER -> layout.entries.filterIsInstance<HomeEntry.Folder>().filter { list != HomeList.Folder(it.name) && arranger.isHere(Piece(it.name, isFolder = true)) }.map { folder ->
            PressEntry(folder.name, painterResource(R.drawable.ic_folder), tinted = true) { arranger.put(piece, Drop.Onto(Piece(folder.name, isFolder = true))) }
        } + entry(R.string.arrange_folder_new) { arranger.intoNewFolder(piece) }
    }
    // An entry closes the menu before it acts, and one that leads to the next step opens it again.
    PressMenu(entries, AboveIcon) { arranger.menu = null }
}

private enum class Step { FIRST, MOVE, FOLDER }

/** In place of the card, and just as high, so that the pages below have their real size. Higher only where its buttons need it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArrangeBar(margin: Dp, asHigh: @Composable () -> Unit) {
    val arranger = LocalArranger.current ?: return
    val actions by rememberUpdatedState(arranger.actions)
    var asked by remember { mutableStateOf<Int?>(null) }
    val changed = arranger.before.isNotEmpty() || arranger.isDraft
    val discard = { if (changed) asked = R.string.arrange_discard_ask else actions.discard() }
    BackHandler(arranger.openFolder == null && !arranger.allAppsOpen()) { discard() }
    var high by remember { mutableIntStateOf(0) }
    Box(Modifier.onGloballyPositioned { arranger.bar = it.boundsInWindow() }) {
        Box(Modifier.onSizeChanged { high = it.height }.alpha(0f).clearAndSetSemantics { }) { asHigh() }
        val drag = arranger.drag
        // Also while something is dragged, or the pages would move.
        Surface(Modifier.fillMaxWidth().heightIn(min = with(LocalDensity.current) { high.toDp() }).then(if (drag == null) Modifier else Modifier.alpha(0f).clearAndSetSemantics { }), color = MaterialTheme.colorScheme.surfaceContainer) {
            FlowRow(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)).padding(horizontal = margin.coerceAtMost(24.dp), vertical = 8.dp),
                Arrangement.spacedBy(8.dp), Arrangement.Center, Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(if (isPhone()) R.string.arrange_more else R.string.arrange_title), Modifier.semantics { heading() }, style = if (isPhone()) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!isPhone()) Text(stringResource(if (arranger.isDraft && arranger.before.isEmpty()) R.string.arrange_draft else R.string.arrange_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (!isPhone()) TextButton(arranger::undo, enabled = arranger.before.isNotEmpty()) { Text(stringResource(R.string.arrange_undo)) }
                Button({ actions.done(arranger.layout) }) { Text(stringResource(R.string.arrange_done)) }
                BarMenu(arranger, discard) { asked = R.string.arrange_school_ask }
            }
        }
        if (drag != null) {
            val here = drag.target == Drop.Away || drag.from == null && arranger.bar.contains(drag.at)
            Box(Modifier.matchParentSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)), contentAlignment = Alignment.Center) {
                Surface(shape = CircleShape, color = if (here) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text(stringResource(if (drag.from == null) R.string.cancel else R.string.arrange_away), Modifier.padding(horizontal = 28.dp, vertical = 14.dp), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
    asked?.let { text ->
        val school = text == R.string.arrange_school_ask
        AlertDialog(
            { asked = null },
            text = { Text(stringResource(text)) },
            confirmButton = { Button({ asked = null; if (school) actions.backToSchool?.invoke() else actions.discard() }) { Text(stringResource(if (school) R.string.arrange_school else R.string.arrange_discard)) } },
            dismissButton = { TextButton({ asked = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun BarMenu(arranger: Arranger, discard: () -> Unit, askSchool: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val more = stringResource(R.string.arrange_menu)

    @Composable
    fun entry(text: Int, enabled: Boolean = true, action: () -> Unit) =
        DropdownMenuItem({ Text(stringResource(text), style = MaterialTheme.typography.bodyLarge) }, { open = false; action() }, enabled = enabled, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp))
    Box {
        IconButton({ open = true }, Modifier.semantics { contentDescription = more }) { Icon(Icons.Filled.MoreVert, null) }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.large) {
            if (isPhone()) entry(R.string.arrange_undo, arranger.before.isNotEmpty(), arranger::undo)
            entry(R.string.arrange_discard, action = discard)
            if (arranger.actions.backToSchool != null) entry(R.string.arrange_school, action = askSchool)
            entry(R.string.arrange_save, arranger.layout.items.isNotEmpty()) { arranger.actions.save(arranger.layout) }
        }
    }
}

/** The open folder, whose name can be changed where it stands. */
@Composable
internal fun ArrangedFolder(arranger: Arranger, arranged: Arranged, state: StartState, actions: StartActions, helped: Boolean) {
    val name = arranger.openFolder ?: return
    val folder = arranged.pages.flatten().find { it.piece == Piece(name, isFolder = true) } ?: return
    var typed by remember { mutableStateOf(name) }
    val from = remember { arranger.spots.entries.find { (spot, _) -> spot.list is HomeList.Page && spot.piece == folder.piece }?.value ?: arranger.screen }
    val close = {
        arranger.rename(typed)
        arranger.openFolder = null
    }
    val label = stringResource(R.string.arrange_folder_name)
    OpenFolder(
        folder, from, closing = false, state, actions, helped, close,
        name = {
            TextField(
                typed, { typed = it }, Modifier.padding(horizontal = 8.dp).semantics { contentDescription = label }, singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
                colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { close() }),
            )
        },
    ) { }
}
