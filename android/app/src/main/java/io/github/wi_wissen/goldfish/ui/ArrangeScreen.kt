package io.github.wi_wissen.goldfish.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.Icons
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.config.HomeList
import io.github.wi_wissen.goldfish.config.dissolve
import io.github.wi_wissen.goldfish.config.newFolder
import io.github.wi_wissen.goldfish.config.renameFolder
import io.github.wi_wissen.goldfish.look.Backdrop
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest

/** An admin arranges the start screen of this tablet. */
class ArrangeState(
    /** Where it began: what the tablet shows now, or what was not finished the last time. */
    val begun: HomeLayout,
    /** Apps and pages of this tablet. */
    val tiles: List<StartTile>,
    /** What stands on the start screen by itself. */
    val fixed: List<StartTile> = emptyList(),
    /** Another one than the school's is in force. */
    val byHand: Boolean = false,
    /** Not finished the last time. */
    val isDraft: Boolean = false,
    val backdrop: Backdrop? = null,
    val themedIcons: Boolean = false,
) {
    fun with(backdrop: Backdrop?, themedIcons: Boolean) = ArrangeState(begun, tiles, fixed, byHand, isDraft, backdrop, themedIcons)
}

interface ArrangeActions {
    /** After every step. */
    fun changed(layout: HomeLayout) = Unit
    fun done(layout: HomeLayout) = Unit
    fun discard() = Unit
    fun backToSchool() = Unit

    /** As a file for the editor of the website. */
    fun save(layout: HomeLayout) = Unit
}

private class Drag(val piece: Piece, val tile: StartTile, val from: HomeList?, at: Offset) {
    var at by mutableStateOf(at)
    var drop by mutableStateOf<Drop?>(null)

    /** It has left the open folder. */
    var outside by mutableStateOf(false)
}

/** Everything that the parts of the page share. */
private class Arranger(val state: ArrangeState, val actions: ArrangeActions) {
    var layout by mutableStateOf(state.begun)
        private set
    val before = mutableStateListOf<HomeLayout>()
    var drag by mutableStateOf<Drag?>(null)
    var folder by mutableStateOf<String?>(null)
    val known = state.tiles.associateBy { Piece(it.id).key }
    val spots = HashMap<Spot, Rect>()

    /** By what can be seen: the folder lies above the pages. */
    var page = Rect.Zero
    var dock = Rect.Zero
    var tray = Rect.Zero
    var inside = Rect.Zero
    var newFolder = ""

    fun change(next: HomeLayout?): Boolean {
        if (next == null) return false
        if (next == layout) return true
        before += layout
        show(next)
        return true
    }

    fun undo() {
        before.removeLastOrNull()?.let(::show)
    }

    private fun show(next: HomeLayout) {
        layout = next
        if (folder?.let { next.pieces(HomeList.Folder(it)).isEmpty() } == true) folder = null
        actions.changed(next)
    }

    fun tile(piece: Piece): StartTile? = if (piece.isFolder) {
        layout.pieces(HomeList.Folder(piece.name)).mapNotNull { known[it.key] }.takeIf { it.isNotEmpty() }?.let { StartTile(piece.name, it) }
    } else {
        known[piece.key]
    }

    fun here(list: HomeList): List<Piece> = layout.pieces(list).filter { tile(it) != null }

    /** Apps and pages that do not stand on the start screen. */
    fun others(): List<StartTile> {
        val placed = layout.grid.flatMapTo(layout.dock.mapTo(HashSet()) { Piece(it).key }) { entry ->
            if (entry is HomeEntry.Folder) entry.items.map { Piece(it).key } else listOf(entry.piece.key)
        }
        return state.tiles.filter { Piece(it.id).key !in placed }
    }

    fun follow() {
        val drag = drag ?: return
        val open = folder
        if (open != null && drag.from is HomeList.Folder && !inside.contains(drag.at)) drag.outside = true
        val areas = if (open != null && !drag.outside) listOf(HomeList.Folder(open) to inside) else listOf(HomeList.Dock to dock, null to tray, HomeList.Grid to page)
        drag.drop = dropAt(drag.at, drag.piece, spots, areas)?.takeIf { layout.drop(drag.piece, it, newFolder) != null }
    }

    fun letGo() {
        val drag = drag ?: return
        this.drag = null
        val to = drag.drop ?: return
        val isNew = to is Drop.Onto && !to.piece.isFolder
        val old = layout
        if (!change(layout.drop(drag.piece, to, newFolder))) return
        if (drag.outside) folder = null
        if (isNew) folder = layout.grid.filterIsInstance<HomeEntry.Folder>().firstOrNull { new -> old.pieces(HomeList.Folder(new.name)).isEmpty() }?.name
    }
}

@Composable
fun ArrangeScreen(state: ArrangeState, actions: ArrangeActions) {
    val current by rememberUpdatedState(actions)
    val arranger = remember(state.begun, state.tiles) {
        Arranger(state, object : ArrangeActions {
            override fun changed(layout: HomeLayout) = current.changed(layout)
        })
    }
    arranger.newFolder = stringResource(R.string.arrange_new_folder)
    var origin by remember { mutableStateOf(Offset.Zero) }
    var leaving by remember { mutableStateOf(false) }
    val discard = { if (arranger.before.isEmpty() && !state.isDraft) actions.discard() else leaving = true }
    BackHandler { if (arranger.folder != null) arranger.folder = null else discard() }
    if (leaving) Question(R.string.arrange_discard_ask, R.string.arrange_discard, { leaving = false }) { leaving = false; actions.discard() }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).onGloballyPositioned { origin = it.positionInWindow() }) {
        if (state.backdrop != null) Image(state.backdrop.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Bar(state, arranger, actions, discard)
            Pages(state, arranger, Modifier.weight(1f))
            Dock(state, arranger)
            Tray(state, arranger)
        }
        arranger.folder?.let { name -> key(name) { FolderPanel(name, state, arranger) } }
        arranger.drag?.let { drag ->
            val half = with(LocalDensity.current) { TILE.toPx() / 2 }
            Box(Modifier.offset { IntOffset((drag.at.x - origin.x - half).roundToInt(), (drag.at.y - origin.y - half).roundToInt()) }) {
                AppIconView(drag.tile, state.themedIcons, Modifier.size(TILE).alpha(0.9f))
            }
        }
    }
}

private val TILE = 60.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Bar(state: ArrangeState, arranger: Arranger, actions: ArrangeActions, discard: () -> Unit) {
    if (isPhone()) return PhoneBar(state, arranger, actions, discard)
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
            FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.arrange_title), Modifier.weight(1f).widthIn(min = 200.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                if (state.byHand) TextButton(rememberSchool(actions)) { Text(stringResource(R.string.arrange_school)) }
                TextButton(arranger::undo, enabled = arranger.before.isNotEmpty()) { Text(stringResource(R.string.arrange_undo)) }
                TextButton(discard) { Text(stringResource(R.string.arrange_discard)) }
                Done(arranger, actions)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Hint(state, Modifier.weight(1f))
                TextButton({ actions.save(arranger.layout) }, enabled = arranger.layout.items.isNotEmpty()) { Text(stringResource(R.string.arrange_save)) }
            }
        }
    }
}

@Composable
private fun Done(arranger: Arranger, actions: ArrangeActions) =
    Button({ actions.done(arranger.layout) }, enabled = arranger.layout.allApps || arranger.layout.items.isNotEmpty()) { Text(stringResource(R.string.arrange_done)) }

/** One line, so that the icons have the room. */
@Composable
private fun PhoneBar(state: ArrangeState, arranger: Arranger, actions: ArrangeActions, discard: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val more = stringResource(R.string.arrange_more)
    val school = rememberSchool(actions)

    @Composable
    fun entry(text: Int, enabled: Boolean = true, action: () -> Unit) =
        DropdownMenuItem({ Text(stringResource(text), style = MaterialTheme.typography.bodyLarge) }, { menu = false; action() }, enabled = enabled, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp))
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.arrange_title), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Done(arranger, actions)
                Box {
                    IconButton({ menu = true }, Modifier.semantics { contentDescription = more }) { Icon(Icons.Filled.MoreVert, null) }
                    DropdownMenu(menu, { menu = false }, shape = MaterialTheme.shapes.large) {
                        entry(R.string.arrange_undo, arranger.before.isNotEmpty(), arranger::undo)
                        entry(R.string.arrange_discard, action = discard)
                        if (state.byHand) entry(R.string.arrange_school, action = school)
                        entry(R.string.arrange_save, arranger.layout.items.isNotEmpty()) { actions.save(arranger.layout) }
                    }
                }
            }
            if (arranger.before.isEmpty()) Hint(state)
        }
    }
}

@Composable
private fun Hint(state: ArrangeState, modifier: Modifier = Modifier) = Text(
    stringResource(if (state.isDraft) R.string.arrange_draft else R.string.arrange_hint),
    modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
)

/** Asks before it does it. */
@Composable
private fun rememberSchool(actions: ArrangeActions): () -> Unit {
    var asked by remember { mutableStateOf(false) }
    if (asked) Question(R.string.arrange_school_ask, R.string.arrange_school, { asked = false }) { asked = false; actions.backToSchool() }
    return { asked = true }
}

@Composable
private fun Question(text: Int, confirm: Int, close: () -> Unit, action: () -> Unit) = androidx.compose.material3.AlertDialog(
    close,
    text = { Text(stringResource(text)) },
    confirmButton = { Button(action) { Text(stringResource(confirm)) } },
    dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
)

/** All pages in one, which scrolls: where a page ends depends on the size of the tablet. */
@Composable
private fun Pages(state: ArrangeState, arranger: Arranger, modifier: Modifier) {
    val scroll = rememberScrollState()
    val edge = with(LocalDensity.current) { 56.dp.toPx() }
    val step = with(LocalDensity.current) { 9.dp.toPx() }
    LaunchedEffect(arranger) {
        snapshotFlow {
            val at = arranger.drag?.at
            val page = arranger.page
            when {
                at == null || arranger.folder != null && arranger.drag?.outside != true || !page.contains(at) -> 0f
                at.y < page.top + edge -> -step
                at.y > page.bottom - edge -> step
                else -> 0f
            }
        }.collectLatest { by ->
            while (by != 0f && scroll.scrollBy(by) != 0f) {
                withFrameNanos { }
                arranger.follow()
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth().onGloballyPositioned { arranger.page = it.boundsInWindow() }) {
        val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
        val margin = if (maxWidth >= 1000.dp) 120.dp else if (maxWidth >= 700.dp) 48.dp else 16.dp
        val columns = ((maxWidth - margin * 2) / (if (isPhone()) 80.dp else 100.dp * scale)).toInt().coerceIn(2, 6)
        val gap = if (isPhone()) 12.dp else 24.dp
        val pieces = arranger.here(HomeList.Grid)
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = margin, vertical = gap)) {
            if (pieces.isEmpty()) Text(stringResource(R.string.arrange_empty), Modifier.fillMaxWidth().softVeil(veil(state)), inkOf(state), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            pieces.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(bottom = gap)) {
                    row.forEach { piece -> key(piece.key) { PieceTile(piece, HomeList.Grid, state, arranger, Modifier.weight(1f), inkOf(state), veil(state)) } }
                    repeat(columns - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun Dock(state: ArrangeState, arranger: Arranger) {
    val label = stringResource(R.string.arrange_dock)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (isPhone()) 4.dp else 8.dp).onGloballyPositioned { arranger.dock = it.boundsInWindow() }
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f), RoundedCornerShape(28.dp)).padding(if (isPhone()) 6.dp else 12.dp).heightIn(min = TILE).semantics { contentDescription = label },
        Arrangement.spacedBy(if (isPhone()) 8.dp else 28.dp, Alignment.CenterHorizontally),
        Alignment.CenterVertically,
    ) {
        state.fixed.forEach { AppIconView(it, state.themedIcons, Modifier.size(TILE).alpha(0.45f)) }
        val pieces = arranger.here(HomeList.Dock)
        pieces.forEach { piece -> key(piece.key) { PieceTile(piece, HomeList.Dock, state, arranger, Modifier, null, Color.Transparent) } }
        if (pieces.isEmpty()) Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What is not on the start screen. Whatever is dropped here leaves it. */
@Composable
private fun Tray(state: ArrangeState, arranger: Arranger) {
    val others = arranger.others()
    val phone = isPhone()
    var open by remember { mutableStateOf(false) }
    Surface(Modifier.onGloballyPositioned { arranger.tray = it.boundsInWindow() }, color = if (arranger.drag?.drop == Drop.Away) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().heightIn(min = if (phone) 48.dp else 130.dp).padding(vertical = if (phone) 0.dp else 12.dp)) {
            if (phone) {
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(if (open) R.string.close else R.string.arrange_show), role = Role.Button) { open = !open }.heightIn(min = 48.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.arrange_others_count, others.size), Modifier.weight(1f), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                    Icon(if (open) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp, null)
                }
            }
            if (!phone || open) {
                Text(
                    stringResource(if (arranger.layout.allApps) R.string.arrange_others else R.string.arrange_others_closed),
                    Modifier.padding(horizontal = if (phone) 16.dp else 24.dp).semantics { heading() }, MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge,
                )
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
                    if (others.isEmpty()) Text(stringResource(R.string.arrange_none), Modifier.padding(8.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                    others.forEach { tile -> key(tile.id) { PieceTile(Piece(tile.id), null, state, arranger, Modifier.width(100.dp), MaterialTheme.colorScheme.onSurface, Color.Transparent) } }
                }
            }
        }
    }
}

@Composable
private fun inkOf(state: ArrangeState) = state.backdrop?.ink?.let { if (it.black) Color.Black else Color.White } ?: MaterialTheme.colorScheme.onSurface

private fun veil(state: ArrangeState) = state.backdrop?.ink?.let { (if (it.black) Color.White else Color.Black).copy(alpha = it.labels) } ?: Color.Transparent

/** A null [list]: not on the start screen. A null [ink]: without its name. */
@Composable
private fun PieceTile(piece: Piece, list: HomeList?, state: ArrangeState, arranger: Arranger, modifier: Modifier, ink: Color?, veil: Color) {
    val tile = arranger.tile(piece) ?: return
    val latest by rememberUpdatedState(piece to tile)
    val touch = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    val place = remember { arrayOf(Rect.Zero) }
    val spot = list?.let { Spot(it, piece) }
    if (spot != null) DisposableEffect(spot) { onDispose { arranger.spots.remove(spot) } }
    val drag = arranger.drag
    val drop = drag?.drop
    val mark = MaterialTheme.colorScheme.primary
    val onto = drop is Drop.Onto && list == HomeList.Grid && drop.piece.key == piece.key
    val beside = (drop as? Drop.Beside)?.takeIf { it.list == list && it.beside?.key == piece.key && drag.piece.key != piece.key }
    Box(
        modifier
            .onGloballyPositioned { place[0] = it.boundsInWindow(); if (spot != null) arranger.spots[spot] = place[0] }
            .drawWithContent {
                val round = CornerRadius(20.dp.toPx())
                if (onto) drawRoundRect(mark.copy(alpha = 0.35f), cornerRadius = round)
                drawContent()
                if (beside != null) drawRoundRect(mark, Offset(if (beside.after) size.width - 4.dp.toPx() else 0f, 0f), Size(4.dp.toPx(), size.height), CornerRadius(2.dp.toPx()))
            }
            .pointerInput(piece.key) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        touch.performHapticFeedback(HapticFeedbackType.LongPress)
                        arranger.drag = Drag(latest.first, latest.second, list, place[0].topLeft + it)
                    },
                    onDragEnd = arranger::letGo,
                    onDragCancel = { arranger.drag = null },
                ) { change, by ->
                    change.consume()
                    arranger.drag?.let { it.at += by }
                    arranger.follow()
                }
            }
            .alpha(if (drag?.piece?.key == piece.key) 0.3f else 1f),
    ) {
        AppTile(tile, state.themedIcons, TILE, { menu = true }, if (ink == null) Modifier else Modifier.fillMaxWidth(), PaddingValues(horizontal = 4.dp, vertical = if (ink == null) 0.dp else 4.dp)) {
            if (ink != null) Text(
                tile.label, Modifier.padding(top = 8.dp).softVeil(veil), ink, style = MaterialTheme.typography.labelLarge,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
        }
        DropdownMenu(menu, { menu = false }, shape = MaterialTheme.shapes.large) { Steps(piece, list, arranger) { menu = false } }
    }
}

/** The same steps without dragging, also for TalkBack and a keyboard. */
@Composable
private fun Steps(piece: Piece, list: HomeList?, arranger: Arranger, close: () -> Unit) {
    var intoFolder by remember { mutableStateOf(false) }
    val layout = arranger.layout

    @Composable
    fun entry(text: String, action: () -> Unit) = DropdownMenuItem({ Text(text, style = MaterialTheme.typography.bodyLarge) }, action, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp))

    /** Only what is possible. */
    @Composable
    fun step(text: Int, next: HomeLayout?) {
        if (next != null && next != layout) entry(stringResource(text)) { close(); arranger.change(next) }
    }
    fun beside(to: HomeList) = layout.drop(piece, Drop.Beside(to, null), "")
    if (intoFolder) {
        layout.grid.filterIsInstance<HomeEntry.Folder>().filter { list != HomeList.Folder(it.name) }.forEach { folder ->
            val next = layout.drop(piece, Drop.Onto(Piece(folder.name, isFolder = true)), "")
            if (next != null) entry(folder.name) { close(); arranger.change(next) }
        }
        HorizontalDivider()
        entry(stringResource(R.string.arrange_folder_new)) {
            close()
            val old = layout.grid.filterIsInstance<HomeEntry.Folder>().map { it.name }
            if (arranger.change(layout.newFolder(piece.name, arranger.newFolder))) {
                arranger.folder = arranger.layout.grid.filterIsInstance<HomeEntry.Folder>().map { it.name }.firstOrNull { it !in old }
            }
        }
        return
    }
    if (piece.isFolder) entry(stringResource(R.string.arrange_open)) { close(); arranger.folder = piece.name }
    if (list != null) {
        step(R.string.arrange_forward, layout.shift(piece, list, -1) { arranger.tile(it) != null })
        step(R.string.arrange_back, layout.shift(piece, list, 1) { arranger.tile(it) != null })
    }
    if (piece.isFolder) {
        step(R.string.arrange_dissolve, layout.dissolve(piece.name))
        return
    }
    if (list != HomeList.Grid) step(R.string.arrange_to_page, beside(HomeList.Grid))
    if (list != HomeList.Dock) step(R.string.arrange_to_dock, beside(HomeList.Dock))
    entry(stringResource(R.string.arrange_to_folder)) { intoFolder = true }
    if (list != null) step(R.string.arrange_away, layout.drop(piece, Drop.Away, ""))
}

/** The open folder with its name. Whoever drags something out of it sees the pages again. */
@Composable
private fun FolderPanel(name: String, state: ArrangeState, arranger: Arranger) {
    var text by remember { mutableStateOf(name) }
    val renamed = arranger.layout.renameFolder(name, text)
    val list = HomeList.Folder(name)
    fun close() {
        if (renamed != null) arranger.change(renamed)
        arranger.folder = null
    }
    val gone = arranger.drag?.outside == true
    Box(
        Modifier.fillMaxSize().alpha(if (gone) 0f else 1f).background(Color.Black.copy(alpha = 0.4f))
            .clickable(remember { MutableInteractionSource() }, null, onClickLabel = stringResource(R.string.close)) { close() }.windowInsetsPadding(WindowInsets.safeDrawing),
        Alignment.Center,
    ) {
        Surface(
            Modifier.padding(24.dp).widthIn(max = 560.dp).onGloballyPositioned { arranger.inside = it.boundsInWindow() }.clip(MaterialTheme.shapes.extraLarge)
                .clickable(remember { MutableInteractionSource() }, null, enabled = false) { },
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.padding(24.dp)) {
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.arrange_folder_name)) }, singleLine = true, isError = renamed == null,
                    supportingText = if (renamed == null) ({ Text(stringResource(R.string.arrange_folder_bad)) }) else null,
                )
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 16.dp)) {
                    arranger.here(list).chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                            row.forEach { piece -> key(piece.key) { PieceTile(piece, list, state, arranger, Modifier.weight(1f), MaterialTheme.colorScheme.onSurface, Color.Transparent) } }
                            repeat(4 - row.size) { Box(Modifier.weight(1f)) }
                        }
                    }
                }
                Button(::close, Modifier.align(Alignment.End), enabled = renamed != null) { Text(stringResource(R.string.arrange_done)) }
            }
        }
    }
}
