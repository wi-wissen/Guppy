// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class HomeEditTest {
    private fun entries(text: String) = text.split(' ').filter(String::isNotEmpty).map {
        if ('=' in it) HomeEntry.Folder(it.substringBefore('='), it.substringAfter('=').split(',')) else HomeEntry.Item(it)
    }

    /** A | between two pages. */
    private fun home(dock: String, pages: String): HomeLayout {
        val apps = dock.split(' ').filter(String::isNotEmpty)
        return if ('|' in pages) HomeLayout(apps, pages.split('|').map(::entries), allApps = true, hasPages = true) else HomeLayout(apps, entries(pages))
    }

    private val start = home("a.b", "c.d Mathe=m.a,m.b e.f https://example.org/x")

    @Test
    fun anItemMoves() {
        assertEquals(home("a.b", "e.f c.d Mathe=m.a,m.b https://example.org/x"), start.place("e.f", HomeList.Page(0), 0))
        assertEquals(home("a.b", "c.d Mathe=m.a,m.b https://example.org/x e.f"), start.place("e.f", HomeList.Page(0)))
        assertEquals(home("a.b e.f", "c.d Mathe=m.a,m.b https://example.org/x"), start.place("e.f", HomeList.Dock))
        assertEquals(home("", "c.d Mathe=a.b,m.a,m.b e.f https://example.org/x"), start.place("a.b", HomeList.Folder("mathe"), 0))
        assertEquals("new", home("a.b", "c.d Mathe=m.a,m.b n.n e.f https://example.org/x"), start.place("n.n", HomeList.Page(0), 2))
        assertEquals(start, start.place("e.f", HomeList.Page(0), 2))
        assertNull("no fifth in the dock", home("a.a a.b a.c a.d", "e.f").place("e.f", HomeList.Dock))
        assertEquals("but another order", home("a.d a.a a.b a.c", "e.f"), home("a.a a.b a.c a.d", "e.f").place("a.d", HomeList.Dock, 0))
        assertNull(start.place("e.f", HomeList.Folder("Physik")))
        assertEquals(home("a.b", "Mathe=m.a,m.b c.d e.f https://example.org/x"), start.placeFolder("mathe", 0, 0))
    }

    @Test
    fun oneAddressStandsOnlyOnce() {
        assertEquals(HomeList.Page(0) to 3, start.find("https://EXAMPLE.org/x"))
        assertEquals(1, start.place("https://EXAMPLE.org/x", HomeList.Dock)!!.items.count { "://" in it })
    }

    @Test
    fun anEmptyFolderGoes() {
        val one = home("", "Mathe=m.a c.d")
        assertEquals(home("", "c.d"), one.without("m.a"))
        assertEquals(home("", "m.a c.d"), one.place("m.a", HomeList.Page(0), 0))
        assertEquals("into itself", one, one.place("m.a", HomeList.Folder("Mathe")))
    }

    @Test
    fun foldersAreMadeRenamedAndDissolved() {
        assertEquals(home("a.b", "c.d Mathe=m.a,m.b Ordner=e.f,m.c https://example.org/x"), start.combine("m.c", "e.f", "Ordner"))
        assertEquals("the number of a second one", HomeEntry.Folder("mathe 2", listOf("e.f", "c.d")), start.combine("c.d", "e.f", "mathe")!!.grid[1])
        assertEquals(home("", "c.d Mathe=m.a,m.b Neu=e.f,a.b https://example.org/x"), start.combine("a.b", "e.f", "Neu"))
        assertNull(start.combine("e.f", "e.f", "Neu"))
        assertNull("not in the dock", start.combine("e.f", "a.b", "Neu"))
        assertEquals(home("a.b", "Neu=c.d Mathe=m.a,m.b e.f https://example.org/x"), start.newFolder("c.d", "Neu"))
        assertEquals(home("", "c.d Mathe=m.a,m.b e.f https://example.org/x Neu=a.b"), start.newFolder("a.b", "Neu"))
        assertEquals(home("a.b", "c.d Physik=m.a,m.b e.f https://example.org/x"), start.renameFolder("Mathe", " Physik "))
        assertEquals(home("a.b", "c.d MATHE=m.a,m.b e.f https://example.org/x"), start.renameFolder("Mathe", "MATHE"))
        for (bad in listOf("", " ", "a\nb", "x".repeat(41))) assertNull(start.renameFolder("Mathe", bad))
        assertNull(home("", "A=m.a B=m.b").renameFolder("A", "b"))
        assertEquals(home("a.b", "c.d m.a m.b e.f https://example.org/x"), start.dissolve("Mathe"))
    }

    @Test
    fun pagesComeAndGo() {
        val two = home("", "a.a a.b|b.a b.b")
        assertEquals(home("", "a.b|b.a b.b a.a"), two.place("a.a", HomeList.Page(1)))
        assertEquals("a new one at the end", home("", "a.b|b.a b.b|a.a"), two.place("a.a", HomeList.Page(2)))
        assertEquals("a list becomes pages with the second one", home("", "a.a|a.b"), home("", "a.a a.b").place("a.b", HomeList.Page(1)))
        assertNull(two.place("a.a", HomeList.Page(3)))
        val one = home("", "a.a|b.a")
        assertEquals("the page before is gone then", listOf(entries("b.a a.a")), one.place("a.a", HomeList.Page(1))!!.pages)
        assertEquals("alone on the last page to a new one", one.pages, one.place("b.a", HomeList.Page(2))!!.pages)
        assertEquals(listOf(entries("b.a")), one.without("a.a").pages)
        assertEquals(home("", "a.a|b.a Mathe=m.a"), home("", "Mathe=m.a a.a|b.a").placeFolder("Mathe", 1, 9))
        val most = HomeLayout(emptyList(), List(20) { listOf(HomeEntry.Item("p.p$it"), HomeEntry.Item("q.q$it")) }, allApps = true, hasPages = true)
        assertNull("the 21st page", most.place("p.p0", HomeList.Page(20)))
    }

    @Test
    fun aSmallerScreenGoesOnRightAfterThePage() {
        fun shown(text: String, room: Int, first: Int = room, away: String = "") = home("", text).onScreen(room, first) { it != HomeEntry.Item(away) }
        assertEquals(listOf(entries("a.a a.b"), entries("a.c"), entries("b.a")), shown("a.a a.b a.c|b.a", 2))
        assertEquals("the settings stand on the first", listOf(entries("a.a"), entries("a.b a.c"), entries("b.a")), shown("a.a a.b a.c|b.a", 2, 1))
        assertEquals("what is not here takes no room", listOf(entries("a.a a.b a.c"), entries("b.a")), shown("a.a a.b a.c|b.a", 2, away = "a.b"))
        assertEquals(emptyList<Any>(), home("", "").onScreen(2))
    }

    /** Whatever an admin does, a tablet and the website can read it, and nothing gets lost. */
    @Test
    fun everyWayLeadsToAGoodFile() {
        val random = Random(7)
        val all = start.items + listOf("n.a", "n.b", "n.c", "n.d")
        val lists = listOf(HomeList.Dock, HomeList.Page(0), HomeList.Page(1), HomeList.Page(2), HomeList.Folder("Mathe"), HomeList.Folder("Ordner"))
        var now = start
        repeat(3_000) {
            val item = all.random(random)
            val removes = random.nextInt(8) == 0
            val next = when {
                removes -> now.without(item)
                else -> when (random.nextInt(6)) {
                    0 -> now.combine(item, all.random(random), "Ordner")
                    1 -> now.newFolder(item, "Mathe")
                    2 -> now.dissolve("Ordner")
                    3 -> now.renameFolder("Ordner", listOf("Neu", "mathe", "Mathe 2").random(random))
                    else -> now.place(item, lists.random(random), random.nextInt(9))
                }
            } ?: return@repeat
            if (!removes) assertTrue(next.items.containsAll(now.items))
            val read = GoldfishConfig.parse(ConfigFile.ANDROID, "{\"version\": 1, \"home\": ${next.toJson()}}".toByteArray())
            assertEquals(next, (read.getOrNull() as AndroidConfig?)?.home)
            now = next
        }
    }
}
