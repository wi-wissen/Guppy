package io.github.wi_wissen.goldfish.ui

import androidx.compose.ui.geometry.Offset
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.config.HomeList
import io.github.wi_wissen.goldfish.config.WebAddress
import io.github.wi_wissen.goldfish.config.combine
import io.github.wi_wissen.goldfish.config.place
import io.github.wi_wissen.goldfish.config.placeFolder
import io.github.wi_wissen.goldfish.config.without
import java.text.Collator
import kotlin.math.min

/** What can be moved: an app or a page of the school by its [name], or a folder. */
data class Piece(val name: String, val isFolder: Boolean = false) {
    val key: String get() = if (isFolder) "folder ${name.lowercase()}" else WebAddress.key(name)
}

internal val HomeEntry.piece: Piece
    get() = when (this) {
        is HomeEntry.Item -> Piece(item)
        is HomeEntry.Folder -> Piece(name, isFolder = true)
    }

internal fun HomeLayout.folder(name: String): HomeEntry.Folder? = entries.filterIsInstance<HomeEntry.Folder>().find { it.name.equals(name, ignoreCase = true) }

/** The pieces of a list, also those that this tablet does not have. */
internal fun HomeLayout.pieces(list: HomeList): List<Piece> = when (list) {
    HomeList.Dock -> dock.map { Piece(it) }
    is HomeList.Page -> pages.getOrNull(list.at).orEmpty().map(HomeEntry::piece)
    is HomeList.Folder -> folder(list.name)?.items.orEmpty().map { Piece(it) }
}

/** Where a piece goes when the finger lets it go. */
sealed interface Drop {
    /** In front of [beside], or to the end. The others make room. */
    data class Into(val list: HomeList, val beside: Piece?) : Drop

    /** Into a folder, or with another piece into a new one. */
    data class Onto(val piece: Piece) : Drop

    /** Off the start screen. The app itself stays. */
    data object Away : Drop
}

/** Null if that is not possible there. */
internal fun HomeLayout.drop(piece: Piece, to: Drop, newFolder: String): HomeLayout? = when (to) {
    Drop.Away -> if (piece.isFolder) folder(piece.name)?.items?.fold(this) { left, item -> left.without(item) } else without(piece.name)
    is Drop.Onto -> when {
        piece.isFolder -> null
        to.piece.isFolder -> place(piece.name, HomeList.Folder(to.piece.name))
        else -> combine(piece.name, to.piece.name, newFolder)
    }
    is Drop.Into -> {
        val at = pieces(to.list).filter { it.key != piece.key }.let { others -> others.indexOfFirst { it.key == to.beside?.key }.let { if (it < 0) others.size else it } }
        when {
            !piece.isFolder -> place(piece.name, to.list, at)
            to.list is HomeList.Page -> placeFolder(piece.name, to.list.at, at)
            else -> null
        }
    }
}

/**
 * As [drop], for the eyes while the finger is still down: what gets empty stays, so that the pages keep their numbers and
 * nothing jumps.
 */
internal fun HomeLayout.preview(piece: Piece, to: Drop.Into): HomeLayout {
    val entry = if (piece.isFolder) folder(piece.name) ?: return this else HomeEntry.Item(piece.name)
    fun <T> List<T>.with(new: T, key: (T) -> String) = toMutableList().apply { add(indexOfFirst { key(it) == to.beside?.key }.let { if (it < 0) size else it }, new) }
    fun List<String>.others() = filter { Piece(it).key != piece.key }
    val others = pages.map { page -> page.filter { it.piece.key != piece.key }.map { if (it is HomeEntry.Folder && !piece.isFolder) it.copy(items = it.items.others()) else it } }
    val dock = dock.others()
    return when (val list = to.list) {
        HomeList.Dock -> copy(dock = dock.with(piece.name) { Piece(it).key }, pages = others)
        is HomeList.Page -> {
            val enough = others + List((list.at + 1 - others.size).coerceAtLeast(0)) { emptyList() }
            copy(dock = dock, pages = enough.mapIndexed { at, page -> if (at == list.at) page.with(entry) { it.piece.key } else page })
        }
        is HomeList.Folder -> copy(
            dock = dock,
            pages = others.map { page -> page.map { if (it is HomeEntry.Folder && it.name.equals(list.name, ignoreCase = true)) it.copy(items = it.items.with(piece.name) { one -> Piece(one).key }) else it } },
        )
    }
}

/** One place forward (-1) or back (1), past what this tablet does not have. Null at the end. */
internal fun HomeLayout.shift(piece: Piece, list: HomeList, by: Int, isHere: (Piece) -> Boolean): HomeLayout? {
    val here = pieces(list).filter(isHere)
    val at = here.indexOfFirst { it.key == piece.key } + by
    if (at !in here.indices) return null
    return drop(piece, Drop.Into(list, (here - here[at - by]).getOrNull(at)), "")
}

/** Where the places of a page are on the screen. The first [skip] ones belong to the row at the bottom, which is too narrow. */
internal class Cells(private val origin: Offset, private val columns: Int, private val width: Float, private val rows: List<Float>, private val bottom: Float, private val icon: Float, private val skip: Int = 0) {
    /** The number of the place at the finger, between 0 and [count], which is the one after the last. */
    fun at(finger: Offset, count: Int): Int {
        val y = finger.y - origin.y
        if (rows.isEmpty() || y >= bottom) return count
        val row = rows.indexOfLast { it <= y }.coerceAtLeast(0)
        val column = ((finger.x - origin.x) / width).toInt().coerceIn(0, columns - 1)
        return (row * columns + column - skip).coerceIn(0, count)
    }

    /** So near to an icon that it means this one, not the gap beside it. The measure is that of Launcher3, CellLayout. */
    fun means(finger: Offset, place: Int): Boolean {
        val row = rows.getOrNull((place + skip) / columns) ?: return false
        val center = origin + Offset(((place + skip) % columns + 0.5f) * width, row + icon / 2)
        val high = (rows.getOrNull((place + skip) / columns + 1) ?: bottom) - row
        return (finger - center).getDistance() <= (min(width, high) / 2 + VISIBLE * icon / 2) / 2
    }

    private companion object {
        /** ICON_VISIBLE_AREA_FACTOR */
        const val VISIBLE = 0.92f
    }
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
    return HomeLayout(dock.map { it.id }, listOf((grid - dock.toSet()).map { HomeEntry.Item(it.id) }).filter { it.isNotEmpty() })
}
