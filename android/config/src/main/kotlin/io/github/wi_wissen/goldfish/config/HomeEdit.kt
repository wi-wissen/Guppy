// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

// Every way to change a start screen by hand, with the same rules as the editor of the website (web/src/layout/model.ts).
// Nothing changes its argument, so a step can be undone. Null: that is not possible.

/** A list of the start screen in which something can stand. */
public sealed interface HomeList {
    public data object Dock : HomeList

    /** The one after the last is a new page. */
    public data class Page(val at: Int) : HomeList

    /** Compared as the file does it: without upper and lower case. */
    public data class Folder(val name: String) : HomeList
}

private fun same(a: String, b: String) = WebAddress.key(a) == WebAddress.key(b)
private fun HomeEntry.isFolder(name: String) = this is HomeEntry.Folder && this.name.lowercase() == name.lowercase()
private fun HomeEntry.isItem(item: String) = this is HomeEntry.Item && same(this.item, item)
private fun <T> List<T>.with(entry: T, at: Int): List<T> = toMutableList().apply { add(at.coerceIn(0, size), entry) }

/** Where [item] stands, and at which place of the list. */
public fun HomeLayout.find(item: String): Pair<HomeList, Int>? {
    dock.indexOfFirst { same(it, item) }.let { if (it >= 0) return HomeList.Dock to it }
    pages.forEachIndexed { page, entries ->
        entries.forEachIndexed { at, entry ->
            if (entry.isItem(item)) return HomeList.Page(page) to at
            if (entry is HomeEntry.Folder) entry.items.indexOfFirst { same(it, item) }.let { if (it >= 0) return HomeList.Folder(entry.name) to it }
        }
    }
    return null
}

/** Without empty pages, and only as pages if there is more than the one that a list is too. */
private fun HomeLayout.on(pages: List<List<HomeEntry>>): HomeLayout? {
    val filled = pages.filter { it.isNotEmpty() }
    if (filled.size > MAX_PAGES || filled.sumOf { it.size } > MAX_GRID) return null
    return copy(pages = filled, hasPages = filled.isNotEmpty() && (hasPages || filled.size > 1))
}

private fun HomeLayout.change(change: (HomeEntry) -> List<HomeEntry>) = pages.map { it.flatMap(change) }

/** Taken out; its page may be empty then, so that the numbers of the others stay. */
private fun HomeLayout.taken(item: String): HomeLayout = copy(
    dock = dock.filterNot { same(it, item) },
    pages = change { entry ->
        when (entry) {
            is HomeEntry.Item -> if (entry.isItem(item)) emptyList() else listOf(entry)
            is HomeEntry.Folder -> entry.copy(items = entry.items.filterNot { same(it, item) }).let { if (it.items.isEmpty()) emptyList() else listOf(it) }
        }
    },
)

private fun HomeLayout.putOn(page: Int, entry: HomeEntry, at: Int): HomeLayout? {
    if (page !in 0..pages.size) return null
    return on(if (page == pages.size) pages + listOf(listOf(entry)) else pages.mapIndexed { here, entries -> if (here == page) entries.with(entry, at) else entries })
}

/** Takes [item] off the start screen. A folder or a page that is empty then goes with it. */
public fun HomeLayout.without(item: String): HomeLayout = taken(item).let { it.on(it.pages)!! }

/** Moves [item], or adds it if it is new. [at] counts without the item itself; more than there are is the end. */
public fun HomeLayout.place(item: String, list: HomeList, at: Int = Int.MAX_VALUE): HomeLayout? {
    // In a folder that has nothing else it already stands, and taking it out would end the folder.
    if (list is HomeList.Folder && grid.any { it.isFolder(list.name) && (it as HomeEntry.Folder).items.all { one -> same(one, item) } }) return this
    val rest = taken(item)
    return when (list) {
        HomeList.Dock -> if (rest.dock.size < MAX_DOCK) rest.copy(dock = rest.dock.with(item, at)).let { it.on(it.pages) } else null
        is HomeList.Page -> rest.putOn(list.at, HomeEntry.Item(item), at)
        is HomeList.Folder -> {
            val folder = rest.grid.find { it.isFolder(list.name) } as HomeEntry.Folder? ?: return null
            if (folder.items.size >= MAX_ITEMS) return null
            rest.on(rest.change { listOf(if (it === folder) folder.copy(items = folder.items.with(item, at)) else it) })
        }
    }
}

/** Moves a folder on the pages. [at] counts without the folder itself. */
public fun HomeLayout.placeFolder(name: String, page: Int, at: Int): HomeLayout? {
    val folder = grid.find { it.isFolder(name) } ?: return null
    return copy(pages = change { if (it === folder) emptyList() else listOf(it) }).putOn(page, folder, at)
}

/** Puts [item] onto [onto], which stands on the pages: both in a new folder there, called [name] or with a number behind it. */
public fun HomeLayout.combine(item: String, onto: String, name: String): HomeLayout? {
    if (same(item, onto) || grid.none { it.isItem(onto) }) return null
    val rest = taken(item)
    return rest.on(rest.change { listOf(if (it.isItem(onto)) HomeEntry.Folder(rest.freeName(name), listOf((it as HomeEntry.Item).item, item)) else it) })
}

/** A new folder with [item] alone: at its place on the pages, otherwise at the end of the last page. */
public fun HomeLayout.newFolder(item: String, name: String): HomeLayout? {
    if (grid.any { it.isItem(item) }) return on(change { listOf(if (it.isItem(item)) HomeEntry.Folder(freeName(name), listOf(item)) else it) })
    val rest = without(item)
    return rest.putOn((rest.pages.size - 1).coerceAtLeast(0), HomeEntry.Folder(rest.freeName(name), listOf(item)), Int.MAX_VALUE)
}

/** Null if the name is empty, too long or that of another folder. */
public fun HomeLayout.renameFolder(old: String, new: String): HomeLayout? {
    val name = new.pyStrip()
    if (name.isEmpty() || name.length > MAX_NAME || name.any(Char::isISOControl)) return null
    if (grid.none { it.isFolder(old) } || grid.any { it.isFolder(name) && !it.isFolder(old) }) return null
    return on(change { listOf(if (it.isFolder(old)) (it as HomeEntry.Folder).copy(name = name) else it) })
}

/** What is in the folder takes its place. */
public fun HomeLayout.dissolve(name: String): HomeLayout? {
    val folder = grid.find { it.isFolder(name) } as HomeEntry.Folder? ?: return null
    return on(change { if (it === folder) folder.items.map(HomeEntry::Item) else listOf(it) })
}

/**
 * As a screen with room for [room] entries shows them: every page with more goes on in one of its own right after it.
 * [counts] says what can be seen; the rest stays where it is. [first] is the room of the first page.
 */
public fun HomeLayout.onScreen(room: Int, first: Int = room, counts: (HomeEntry) -> Boolean = { true }): List<List<HomeEntry>> {
    val shown = ArrayList<List<HomeEntry>>()
    for (page in pages) {
        var here = ArrayList<HomeEntry>()
        var seen = 0
        for (entry in page) {
            if (counts(entry)) {
                if (seen == if (shown.isEmpty()) first else room) {
                    shown += here
                    here = ArrayList()
                    seen = 0
                }
                seen++
            }
            here += entry
        }
        shown += here
    }
    return shown
}

private fun HomeLayout.freeName(name: String): String =
    generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name $it" }.first { free -> grid.none { it.isFolder(free) } }
