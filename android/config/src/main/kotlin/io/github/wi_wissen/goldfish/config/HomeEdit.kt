// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

// Every way to change a start screen by hand, with the same rules as the editor of the website (web/src/layout/model.ts).
// Nothing changes its argument, so a step can be undone. Null: that is not possible.

/** A list of the start screen in which something can stand. */
public sealed interface HomeList {
    public data object Dock : HomeList
    public data object Grid : HomeList

    /** Compared as the file does it: without upper and lower case. */
    public data class Folder(val name: String) : HomeList
}

private fun same(a: String, b: String) = WebAddress.key(a) == WebAddress.key(b)
private fun HomeEntry.isFolder(name: String) = this is HomeEntry.Folder && this.name.lowercase() == name.lowercase()
private fun HomeEntry.isItem(item: String) = this is HomeEntry.Item && same(this.item, item)

/** Where [item] stands, and at which place of the list. */
public fun HomeLayout.find(item: String): Pair<HomeList, Int>? {
    dock.indexOfFirst { same(it, item) }.let { if (it >= 0) return HomeList.Dock to it }
    grid.forEachIndexed { at, entry ->
        if (entry.isItem(item)) return HomeList.Grid to at
        if (entry is HomeEntry.Folder) entry.items.indexOfFirst { same(it, item) }.let { if (it >= 0) return HomeList.Folder(entry.name) to it }
    }
    return null
}

/** Takes [item] off the start screen. A folder that is empty then goes with it. */
public fun HomeLayout.without(item: String): HomeLayout = copy(
    dock = dock.filterNot { same(it, item) },
    grid = grid.mapNotNull { entry ->
        when (entry) {
            is HomeEntry.Item -> entry.takeUnless { it.isItem(item) }
            is HomeEntry.Folder -> entry.copy(items = entry.items.filterNot { same(it, item) }).takeIf { it.items.isNotEmpty() }
        }
    },
)

private fun <T> List<T>.with(entry: T, at: Int): List<T> = toMutableList().apply { add(at.coerceIn(0, size), entry) }

/** Moves [item], or adds it if it is new. [at] counts without the item itself; more than there are is the end. */
public fun HomeLayout.place(item: String, list: HomeList, at: Int = Int.MAX_VALUE): HomeLayout? {
    // In the only folder that has nothing else it already stands, and taking it out would end the folder.
    if (list is HomeList.Folder && grid.any { it.isFolder(list.name) && (it as HomeEntry.Folder).items.all { one -> same(one, item) } }) return this
    val rest = without(item)
    return when (list) {
        HomeList.Dock -> if (rest.dock.size < MAX_DOCK) rest.copy(dock = rest.dock.with(item, at)) else null
        HomeList.Grid -> if (rest.grid.size < MAX_GRID) rest.copy(grid = rest.grid.with(HomeEntry.Item(item), at)) else null
        is HomeList.Folder -> {
            val folder = rest.grid.find { it.isFolder(list.name) } as HomeEntry.Folder? ?: return null
            if (folder.items.size >= MAX_ITEMS) return null
            rest.copy(grid = rest.grid.map { if (it === folder) folder.copy(items = folder.items.with(item, at)) else it })
        }
    }
}

/** Moves a folder on the pages. [at] counts without the folder itself. */
public fun HomeLayout.placeFolder(name: String, at: Int): HomeLayout? {
    val folder = grid.find { it.isFolder(name) } ?: return null
    return copy(grid = (grid - folder).with(folder, at))
}

/** Puts [item] onto [onto], which stands on the pages: both in a new folder there, called [name] or with a number behind it. */
public fun HomeLayout.combine(item: String, onto: String, name: String): HomeLayout? {
    if (same(item, onto) || grid.none { it.isItem(onto) }) return null
    val rest = without(item)
    return rest.copy(grid = rest.grid.map { if (it.isItem(onto)) HomeEntry.Folder(rest.freeName(name), listOf((it as HomeEntry.Item).item, item)) else it })
}

/** A new folder with [item] alone: at its place on the pages, otherwise at the end. */
public fun HomeLayout.newFolder(item: String, name: String): HomeLayout? {
    if (grid.any { it.isItem(item) }) return copy(grid = grid.map { if (it.isItem(item)) HomeEntry.Folder(freeName(name), listOf(item)) else it })
    val rest = without(item)
    return if (rest.grid.size < MAX_GRID) rest.copy(grid = rest.grid + HomeEntry.Folder(rest.freeName(name), listOf(item))) else null
}

/** Null if the name is empty, too long or that of another folder. */
public fun HomeLayout.renameFolder(old: String, new: String): HomeLayout? {
    val name = new.pyStrip()
    if (name.isEmpty() || name.length > MAX_NAME || name.any(Char::isISOControl)) return null
    if (grid.none { it.isFolder(old) } || grid.any { it.isFolder(name) && !it.isFolder(old) }) return null
    return copy(grid = grid.map { if (it.isFolder(old)) (it as HomeEntry.Folder).copy(name = name) else it })
}

/** What is in the folder takes its place. */
public fun HomeLayout.dissolve(name: String): HomeLayout? {
    val folder = grid.find { it.isFolder(name) } as HomeEntry.Folder? ?: return null
    if (grid.size - 1 + folder.items.size > MAX_GRID) return null
    return copy(grid = grid.flatMap { if (it === folder) folder.items.map(HomeEntry::Item) else listOf(it) })
}

private fun HomeLayout.freeName(name: String): String =
    generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name $it" }.first { free -> grid.none { it.isFolder(free) } }
