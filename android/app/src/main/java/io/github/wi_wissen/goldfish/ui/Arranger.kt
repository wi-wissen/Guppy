package io.github.wi_wissen.goldfish.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.config.HomeList
import io.github.wi_wissen.goldfish.config.newFolder
import io.github.wi_wissen.goldfish.config.onScreen
import io.github.wi_wissen.goldfish.config.renameFolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Null: the start screen as everybody has it, on which nothing moves. */
val LocalArranger = staticCompositionLocalOf<Arranger?> { null }

/** Where a piece is on the screen. A null [list] is "Alle Apps". */
data class Spot(val list: HomeList?, val piece: Piece)

/** What the bar offers beside undoing. */
class ArrangeActions(
    val done: (HomeLayout) -> Unit = {},
    val discard: () -> Unit = {},
    /** Null: what is in force is the school's. */
    val backToSchool: (() -> Unit)? = null,
    /** As a file for the editor of the website. */
    val save: (HomeLayout) -> Unit = {},
)

/**
 * An admin arranges the start screen on the start screen itself, as in the Pixel Launcher: hold, drag, let go. The times
 * and distances are those of Launcher3 (Workspace, Folder, SpringLoadedDragController). One thing is different, because
 * the format has no gaps: the others close up at once, and while the finger is down the free place shows where a piece
 * lands.
 */
@Stable
class Arranger(
    begun: HomeLayout,
    val isDraft: Boolean,
    /** Apps and pages of this tablet. */
    tiles: List<StartTile>,
    private val newFolder: String,
    private val scope: CoroutineScope,
    val actions: ArrangeActions,
    private val changed: (HomeLayout) -> Unit = {},
) {
    private val known = tiles.associateBy { Piece(it.id).key }

    var layout by mutableStateOf(begun)
        private set
    internal val before = mutableStateListOf<HomeLayout>()

    var drag by mutableStateOf<Drag?>(null)
        private set

    /** The piece whose menu is open. */
    var menu by mutableStateOf<Spot?>(null)

    /** The name of the open folder. */
    var openFolder by mutableStateOf<String?>(null)

    /** Said once, for example that a page is full. */
    var message by mutableStateOf<Int?>(null)

    /** The page in front, and whether the finger waits at the edge for the one before (-1) or after it (1). */
    var page by mutableStateOf(0)
    var edge by mutableStateOf(0)
        private set

    class Drag(val piece: Piece, val from: HomeList?, at: Offset) {
        var at by mutableStateOf(at)

        /** What happens if the finger lets go now. */
        var target by mutableStateOf<Drop?>(null)

        /** Where the others have made room already. */
        internal var settled by mutableStateOf<Drop.Into?>(null)
        internal var full = false
    }

    // Written by what is on the screen, read by the finger.
    internal val spots = HashMap<Spot, Rect>()
    internal val cells = HashMap<HomeList, Cells>()
    internal var screen = Rect.Zero
    internal var bar = Rect.Zero
    internal var dock = Rect.Zero
    internal var inside = Rect.Zero
    internal var allAppsOpen: () -> Boolean = { false }
    internal var closeAllApps: () -> Unit = {}

    /** Where the finger let a piece go, so that its icon glides from there. */
    internal var landing: Pair<String, Offset>? = null

    private var firstRoom = Int.MAX_VALUE
    private var room = Int.MAX_VALUE

    /** What is seen: while something is dragged, with the free place for it. */
    internal val shown: HomeLayout
        get() = drag?.let { drag -> drag.settled?.let { layout.preview(drag.piece, it) } } ?: layout

    private fun isHere(entry: HomeEntry) = if (entry is HomeEntry.Folder) entry.items.any { Piece(it).key in known } else entry.piece.key in known
    internal fun isHere(piece: Piece) = if (piece.isFolder) layout.folder(piece.name)?.let(::isHere) == true else piece.key in known
    internal fun here(list: HomeList, of: HomeLayout = layout): List<Piece> =
        if (list is HomeList.Page) of.pages.getOrNull(list.at).orEmpty().filter { isHere(it) || it.piece.key == drag?.piece?.key }.map { it.piece } else of.pieces(list).filter { it.key in known }

    internal fun tile(piece: Piece): StartTile? =
        if (piece.isFolder) layout.folder(piece.name)?.let { folder -> StartTile(folder.name, folder.items.mapNotNull { known[Piece(it).key] }) } else known[piece.key]

    internal fun isPlaced(piece: Piece) = layout.items.any { Piece(it).key == piece.key }

    private fun roomOn(page: Int) = if (page == 0) firstRoom else room
    private fun isFull(list: HomeList, piece: Piece) = when (list) {
        HomeList.Dock -> layout.pieces(list).count { it.key != piece.key } >= DOCK_PLACES
        is HomeList.Page -> here(list).count { it.key != piece.key } >= roomOn(list.at)
        is HomeList.Folder -> false
    }

    /** The pages of the school as this screen breaks them. No step of anybody, so nothing to undo. */
    internal fun fit(first: Int, room: Int) {
        firstRoom = first.coerceAtLeast(1)
        this.room = room.coerceAtLeast(1)
        val pages = layout.onScreen(this.room, firstRoom, ::isHere).filter { it.isNotEmpty() }
        if (pages != layout.pages) layout = layout.copy(pages = pages, hasPages = layout.hasPages || pages.size > 1)
    }

    internal fun change(next: HomeLayout?): Boolean {
        if (next == null) return false
        if (next != layout) {
            before += layout
            show(next)
        }
        return true
    }

    internal fun undo() {
        before.removeLastOrNull()?.let(::show)
    }

    private fun show(next: HomeLayout) {
        layout = next
        if (openFolder?.let { next.folder(it) } == null) openFolder = null
        changed(next)
    }

    /** A name that is not possible is as if nobody had typed it. */
    internal fun rename(name: String) {
        val old = openFolder ?: return
        val next = layout.renameFolder(old, name) ?: return
        openFolder = name.trim()
        change(next)
    }

    internal fun put(piece: Piece, to: Drop) {
        val list = (to as? Drop.Into)?.list
        if (list != null && isFull(list, piece)) message = noRoom(list) else change(layout.drop(piece, to, newFolder))
    }

    /** The first page from here on with room, otherwise a new one. */
    internal fun add(piece: Piece) {
        val at = (page..layout.pages.size).first { !isFull(HomeList.Page(it), piece) }
        if (change(layout.drop(piece, Drop.Into(HomeList.Page(at), null), newFolder))) {
            closeAllApps()
            goTo = at
        }
    }

    internal fun intoNewFolder(piece: Piece) {
        change(layout.newFolder(piece.name, newFolder))
    }

    /** A page that somebody wants to see, taken by the pages. */
    internal var goTo by mutableStateOf<Int?>(null)

    private fun noRoom(list: HomeList) = if (list == HomeList.Dock) R.string.arrange_dock_full else R.string.arrange_page_full

    // --- The finger ------------------------------------------------------------------------------

    internal fun spotAt(at: Offset): Spot? = spots.entries.filter { (spot, place) ->
        val seen = when {
            openFolder != null -> spot.list == HomeList.Folder(openFolder!!)
            allAppsOpen() -> spot.list == null
            else -> spot.list == HomeList.Dock || spot.list == HomeList.Page(page)
        }
        seen && place.contains(at)
    }.minByOrNull { (_, place) -> (place.center - at).getDistance() }?.key

    internal fun lift(spot: Spot, at: Offset) {
        menu = null
        drag = Drag(spot.piece, spot.list, at)
        if (spot.list == null) closeAllApps()
        move(at)
    }

    private var waiting: Job? = null
    private var waitsFor: Any? = null

    private fun after(what: Any?, delayMs: Long, action: () -> Unit) {
        if (what == waitsFor) return
        waiting?.cancel()
        waitsFor = what
        waiting = if (what == null) null else scope.launch {
            delay(delayMs)
            action()
        }
    }

    internal fun move(at: Offset) {
        val drag = drag ?: return
        drag.at = at
        val folder = openFolder
        edge = when {
            folder != null || bar.contains(at) -> 0
            at.x < screen.left + EDGE * screen.width -> -1
            at.x > screen.right - EDGE * screen.width -> 1
            else -> 0
        }
        drag.full = false
        when {
            folder != null && !inside.contains(at) -> {
                drag.target = null
                after("outside", LEAVE_MS) { openFolder = null; waitsFor = null; move(drag.at) }
            }
            folder != null -> aim(HomeList.Folder(folder))
            // An app from "Alle Apps" stands nowhere yet: there the bar means that nothing happens.
            bar.contains(at) -> {
                after(null, 0) { }
                drag.target = Drop.Away.takeIf { drag.from != null }
            }
            dock.contains(at) -> if (drag.piece.isFolder) none() else aim(HomeList.Dock)
            else -> aim(HomeList.Page(page))
        }
    }

    private fun none() {
        after(null, 0) { }
        drag?.target = null
    }

    private fun aim(list: HomeList) {
        val drag = drag ?: return
        val pieces = here(list, shown)
        val place = when (list) {
            HomeList.Dock -> pieces.filter { it.key != drag.piece.key }.count { piece -> spots[Spot(list, piece)]?.let { it.center.x < drag.at.x } == true }
            else -> cells[list]?.at(drag.at, pieces.size) ?: pieces.size
        }
        val there = pieces.getOrNull(place).takeIf { list != HomeList.Dock }
        // It is here already.
        if (there?.key == drag.piece.key) {
            after(null, 0) { }
            drag.target = drag.settled ?: Drop.Into(list, pieces.getOrNull(place + 1))
            return
        }
        if (there != null && list is HomeList.Page && !drag.piece.isFolder && cells[list]?.means(drag.at, place) == true) {
            after(null, 0) { }
            drag.target = Drop.Onto(there)
            return
        }
        if (isFull(list, drag.piece)) {
            none()
            drag.full = true
            return
        }
        val target = Drop.Into(list, pieces.filter { it.key != drag.piece.key }.getOrNull(place))
        drag.target = target
        if (target == drag.settled) return after(null, 0) { }
        val wait = when {
            there == null -> 0L
            list is HomeList.Folder -> ROOM_IN_FOLDER_MS
            else -> ROOM_MS
        }
        if (wait == 0L) {
            after(null, 0) { }
            drag.settled = target
        } else {
            after(target, wait) { drag.settled = target }
        }
    }

    internal fun letGo() {
        val drag = drag ?: return
        end()
        val to = drag.target
        if (to != null && to != Drop.Away) landing = drag.piece.key to drag.at
        if (to != null) change(layout.drop(drag.piece, to, newFolder)) else if (drag.full) message = noRoom(if (dock.contains(drag.at)) HomeList.Dock else HomeList.Page(page))
    }

    internal fun end() {
        after(null, 0) { }
        edge = 0
        drag = null
    }

    internal companion object {
        /** Workspace.REORDER_TIMEOUT, Folder.REORDER_DELAY, Folder.ON_EXIT_CLOSE_DELAY, SpringLoadedDragController. */
        const val ROOM_MS = 650L
        const val ROOM_IN_FOLDER_MS = 250L
        const val LEAVE_MS = 400L
        const val NEXT_PAGE_MS = 500L

        /** A part of the width. */
        const val EDGE = 0.05f
        const val DOCK_PLACES = 4

        /** deep_shortcuts_start_drag_threshold: so far until the menu goes and the icon comes along. */
        val LIFTS = 16.dp
    }
}

/**
 * On the page as a whole, because the icon under the finger may go away while it is dragged, for example with "Alle
 * Apps". Before a piece is held long enough, nothing is taken from those below.
 */
internal fun Modifier.lifts(arranger: Arranger, tick: () -> Unit): Modifier = pointerInput(arranger) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        fun window(at: Offset) = at + arranger.screen.topLeft
        val spot = arranger.spotAt(window(down.position)) ?: return@awaitEachGesture
        val gone = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val finger = awaitPointerEvent(PointerEventPass.Initial).changes.find { it.id == down.id } ?: break
                if (!finger.pressed || (finger.position - down.position).getDistance() > viewConfiguration.touchSlop) break
            }
        }
        if (gone != null) return@awaitEachGesture
        tick()
        arranger.menu = spot
        while (true) {
            val finger = awaitPointerEvent(PointerEventPass.Initial).changes.find { it.id == down.id }
            if (finger == null || !finger.pressed) {
                // Android takes the finger away, for example for a gesture of its own: nothing has happened.
                if (finger == null || finger.isConsumed) arranger.end() else arranger.letGo()
                finger?.consume()
                break
            }
            finger.consume()
            when {
                arranger.drag != null -> arranger.move(window(finger.position))
                (finger.position - down.position).getDistance() > Arranger.LIFTS.toPx() -> arranger.lift(spot, window(finger.position))
            }
        }
    }
}
