// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import io.github.wi_wissen.goldfish.config.ProblemCode.DUPLICATE
import io.github.wi_wissen.goldfish.config.ProblemCode.EMPTY
import io.github.wi_wissen.goldfish.config.ProblemCode.VALUE

// "home" and "app_sets" of android.json: what stands where on the start screen, and which apps belong together.
// The rules are listed in android/config/API.md.

/** So many fit on the screen. The other limits only guard against broken files. */
internal const val MAX_DOCK = 4
internal const val MAX_GRID = 200
internal const val MAX_PAGES = 20
internal const val MAX_ITEMS = 200
private const val MAX_SETS = 100
internal const val MAX_NAME = 40

internal fun checkHome(c: Checker, node: Node.Obj): HomeLayout {
    c.keys(node, listOf("dock", "grid", "pages", "all_apps"))
    val inDock = HashSet<String>()
    val dockList = c.list(node, "dock")
    val dock = dockList?.items.orEmpty().mapIndexedNotNull { at, item -> checkItem(c, at, item, inDock) }
    if (dockList != null) atMost(c, dockList, "dock", MAX_DOCK)

    // Each of the two stands for itself beside the dock: a file may have both, and then "pages" counts.
    val gridList = c.list(node, "grid")
    val grid = checkEntries(c, gridList, HashSet(inDock), HashSet())
    if (gridList != null) atMost(c, gridList, "grid", MAX_GRID)
    val pagesList = c.list(node, "pages")
    val pages = checkPages(c, pagesList, HashSet(inDock))

    val allApps = c.bool(node, "all_apps") ?: true
    val inForce = if (pagesList?.items.isNullOrEmpty()) gridList else pagesList
    if (!allApps && dockList?.items.isNullOrEmpty() && inForce?.items.isNullOrEmpty()) {
        c.addAt(
            node, "all_apps", EMPTY,
            "without \"all_apps\", \"dock\", \"grid\" or \"pages\" must name something, or no app could be opened.",
            "ohne \"all_apps\" muss in \"dock\", \"grid\" oder \"pages\" etwas stehen, sonst ließe sich keine App öffnen.",
        )
    }
    return if (pages.isEmpty()) HomeLayout(dock, grid, allApps) else HomeLayout(dock, pages, allApps, hasPages = true)
}

private fun checkEntries(c: Checker, list: Node.Arr?, seen: MutableSet<String>, names: MutableSet<String>): List<HomeEntry> =
    list?.items.orEmpty().mapIndexedNotNull { at, item ->
        if (item is Node.Obj) checkFolder(c, item, seen, names) else checkItem(c, at, item, seen)?.let(HomeEntry::Item)
    }

private fun checkPages(c: Checker, list: Node.Arr?, seen: MutableSet<String>): List<List<HomeEntry>> {
    if (list == null) return emptyList()
    val names = HashSet<String>()
    var entries = 0
    val pages = list.items.mapIndexedNotNull { at, item ->
        val page = c.asList(at.toString(), item) ?: return@mapIndexedNotNull null
        entries += page.items.size
        if (page.items.isEmpty()) c.add(page, EMPTY, "a page is empty.", "eine Seite ist leer.")
        checkEntries(c, page, seen, names)
    }
    atMost(c, list, "pages", MAX_PAGES)
    if (entries > MAX_GRID) {
        c.add(
            list, VALUE, "\"pages\" can have at most $MAX_GRID entries together.",
            "\"pages\" kann zusammen höchstens $MAX_GRID Einträge haben.",
        )
    }
    return pages
}

private fun checkFolder(c: Checker, node: Node.Obj, seen: MutableSet<String>, names: MutableSet<String>): HomeEntry.Folder {
    c.keys(node, listOf("folder", "items"), required = listOf("folder", "items"))
    val name = checkName(c, node, "folder", names, "the folder", "der Ordner")
    return HomeEntry.Folder(name, checkItems(c, node, seen))
}

internal fun checkAppSets(c: Checker, list: Node.Arr): List<AppSet> {
    atMost(c, list, "app_sets", MAX_SETS)
    val names = HashSet<String>()
    return list.items.mapIndexedNotNull { at, item ->
        val set = c.asObject(at.toString(), item) ?: return@mapIndexedNotNull null
        c.keys(set, listOf("name", "items"), required = listOf("name", "items"))
        val name = checkName(c, set, "name", names, "the app set", "die App-Auswahl")
        AppSet(name, checkItems(c, set, HashSet()))
    }
}

private fun checkName(c: Checker, node: Node.Obj, key: String, seen: MutableSet<String>, en: String, de: String): String {
    val text = c.text(node, key) ?: return ""
    val name = text.pyStrip()
    if (name.length > MAX_NAME || name.any(Char::isISOControl)) {
        c.addAt(
            node, key, VALUE,
            "\"$key\" is a name of at most $MAX_NAME characters in one line.",
            "\"$key\" ist ein Name mit höchstens $MAX_NAME Zeichen in einer Zeile.",
        )
    } else if (!seen.add(name.lowercase())) {
        c.addAt(node, key, DUPLICATE, "$en \"${echo(name)}\" is listed twice.", "$de \"${echo(name)}\" steht doppelt in der Liste.")
    }
    return name
}

private fun checkItems(c: Checker, node: Node.Obj, seen: MutableSet<String>): List<String> {
    val list = c.list(node, "items") ?: return emptyList()
    if (list.items.isEmpty()) c.add(list, EMPTY, "\"items\" is empty.", "\"items\" ist leer.")
    atMost(c, list, "items", MAX_ITEMS)
    return list.items.mapIndexedNotNull { at, item -> checkItem(c, at, item, seen) }
}

/** An app or the address of a bookmark, which was not listed before. */
private fun checkItem(c: Checker, at: Int, node: Node, seen: MutableSet<String>): String? {
    val item = c.asText(at.toString(), node) ?: return null
    if ("://" !in item) return item.takeIf { checkPackageName(c, node, item, seen) }
    val address = if (isWebAddress(item)) Address.split(item) else null
    val shown = echo(redactAddress(item))
    if (address?.host == null || !address.portOk || '@' in address.authority) {
        c.add(
            node, VALUE,
            "\"$shown\" is not an http:// or https:// address without a user name.",
            "\"$shown\" ist keine http://- oder https://-Adresse ohne Benutzernamen.",
        )
        return null
    }
    if (!seen.add(WebAddress.key(item))) {
        c.add(node, DUPLICATE, "\"$shown\" is listed twice.", "\"$shown\" steht doppelt in der Liste.")
        return null
    }
    return item
}

private fun atMost(c: Checker, list: Node.Arr, key: String, most: Int) {
    if (list.items.size > most) {
        c.add(list, VALUE, "\"$key\" can have at most $most entries.", "\"$key\" kann höchstens $most Einträge haben.")
    }
}
