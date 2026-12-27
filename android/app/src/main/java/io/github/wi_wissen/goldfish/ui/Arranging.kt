package io.github.wi_wissen.goldfish.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.config.HomeList
import io.github.wi_wissen.goldfish.config.WebAddress
import io.github.wi_wissen.goldfish.config.combine
import io.github.wi_wissen.goldfish.config.place
import io.github.wi_wissen.goldfish.config.placeFolder
import io.github.wi_wissen.goldfish.config.without
import java.text.Collator
import kotlin.math.abs

/** What can be moved: an app or a page by its [name], or a folder. */
data class Piece(val name: String, val isFolder: Boolean = false) {
    val key: String get() = if (isFolder) "folder ${name.lowercase()}" else WebAddress.key(name)
}

internal val HomeEntry.piece: Piece
    get() = when (this) {
        is HomeEntry.Item -> Piece(item)
        is HomeEntry.Folder -> Piece(name, isFolder = true)
    }

/** The pieces of a list, also those that this tablet does not have. */
internal fun HomeLayout.pieces(list: HomeList): List<Piece> = when (list) {
    HomeList.Dock -> dock.map { Piece(it) }
    HomeList.Grid -> grid.map(HomeEntry::piece)
    is HomeList.Folder -> grid.filterIsInstance<HomeEntry.Folder>().find { it.name.equals(list.name, ignoreCase = true) }?.items.orEmpty().map { Piece(it) }
}

/** Where a piece goes when the finger lets it go. */
sealed interface Drop {
    /** Before or [after] the piece [beside], or to the end. */
    data class Beside(val list: HomeList, val beside: Piece?, val after: Boolean = false) : Drop

    /** Into a folder, or with another piece into a new one. */
    data class Onto(val piece: Piece) : Drop

    /** Off the start screen. */
    data object Away : Drop
}

/** Null if that is not possible there. */
internal fun HomeLayout.drop(piece: Piece, to: Drop, newFolder: String): HomeLayout? = when (to) {
    Drop.Away -> if (piece.isFolder) null else without(piece.name)
    is Drop.Onto -> when {
        piece.isFolder -> null
        to.piece.isFolder -> place(piece.name, HomeList.Folder(to.piece.name))
        else -> combine(piece.name, to.piece.name, newFolder)
    }
    is Drop.Beside -> {
        val others = pieces(to.list).filter { it.key != piece.key }
        val found = others.indexOfFirst { it.key == to.beside?.key }
        val at = if (found < 0) others.size else if (to.after) found + 1 else found
        when {
            to.beside?.key == piece.key -> this
            !piece.isFolder -> place(piece.name, to.list, at)
            to.list == HomeList.Grid -> placeFolder(piece.name, at)
            else -> null
        }
    }
}

/** One place forward (-1) or back (1), past what this tablet does not have. Null at the end. */
internal fun HomeLayout.shift(piece: Piece, list: HomeList, by: Int, isHere: (Piece) -> Boolean): HomeLayout? {
    val here = pieces(list).filter(isHere)
    val beside = here.getOrNull(here.indexOfFirst { it.key == piece.key } + by) ?: return null
    return drop(piece, Drop.Beside(list, beside, after = by > 0), "")
}

/** Where a piece is on the screen. */
internal data class Spot(val list: HomeList, val piece: Piece)

/** What lies under the finger. [areas] are the lists that can be seen, the uppermost first; a null list takes pieces away. */
internal fun dropAt(at: Offset, dragged: Piece, spots: Map<Spot, Rect>, areas: List<Pair<HomeList?, Rect>>): Drop? {
    val (list, _) = areas.firstOrNull { (_, area) -> area.contains(at) } ?: return null
    if (list == null) return Drop.Away
    if (dragged.isFolder && list != HomeList.Grid) return null
    val there = spots.filterKeys { it.list == list }
    val (spot, place) = there.minByOrNull { (_, rect) -> far(at.y, rect.top, rect.bottom) * 1_000 + far(at.x, rect.left, rect.right) } ?: return Drop.Beside(list, null)
    // The middle of an icon means this one, its edges the gap beside it.
    val inMiddle = place.contains(at) && abs(at.x - place.center.x) < place.width * MIDDLE
    if (inMiddle && list == HomeList.Grid && !dragged.isFolder && spot.piece.key != dragged.key) return Drop.Onto(spot.piece)
    return Drop.Beside(list, spot.piece, after = at.x > place.center.x)
}

/**
 * What the start screen shows while nobody has arranged it: as a beginning. [apps] in the order of the start screen, the
 * [first] ones are the school's.
 */
internal fun beginning(apps: List<StartTile>, first: Int, pages: List<StartTile>, browser: String?): HomeLayout {
    val collator = Collator.getInstance()
    val own = apps.take(first)
    val dock = (own.ifEmpty { apps.filter { it.id == browser } } + apps).distinctBy { it.id }.take(DOCK_APPS)
    val grid = own + (apps.drop(first) + pages).sortedWith { a, b -> collator.compare(a.label, b.label) }
    return HomeLayout(dock.map { it.id }, (grid - dock.toSet()).map { HomeEntry.Item(it.id) })
}

private fun far(at: Float, from: Float, to: Float) = if (at < from) from - at else if (at > to) at - to else 0f

private const val MIDDLE = 0.24f
