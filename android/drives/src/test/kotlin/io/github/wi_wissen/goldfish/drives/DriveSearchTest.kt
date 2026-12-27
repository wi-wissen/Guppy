// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveSearchTest {
    private val paths = listOf(
        "Physik/", "Physik/Versuch 1.txt", "Physik/Alt/", "Physik/Alt/versuch.odt", "Versuche/", "Übung.txt", "U\u0308bung Mac.txt",
        ".goldfish.json", ".versteckt/", ".versteckt/Versuch.txt",
    )
    private val looked = mutableListOf<String>()

    private fun list(folder: DrivePath): List<DriveEntry> {
        looked += "$folder"
        return paths.map { DrivePath.parse(it.removeSuffix("/")) to it.endsWith("/") }.filter { it.first.parent == folder }
            .map { (path, isFolder) -> DriveEntry(path, isFolder, 0, null, null) }
    }

    private fun DriveFindings.names() = entries.map { "${it.path}" }

    @Test
    fun findsPartsOfNamesTheNearestFirst() {
        val found = DriveSearch().run(" VERSUCH ", ::list)
        assertEquals(listOf("Versuche", "Physik/Versuch 1.txt", "Physik/Alt/versuch.odt"), found.names())
        assertTrue(found.complete)
        assertFalse("hidden folders stay hidden", ".versteckt" in looked)
        assertEquals("both ways to write it", 2, DriveSearch().run("übung", ::list).entries.size)
        assertEquals(emptyList<String>(), DriveSearch().run("goldfish", ::list).names())
        looked.clear()
        assertTrue(DriveSearch().run("  ", ::list).complete)
        assertEquals("nothing to look for", emptyList<String>(), looked)
    }

    @Test
    fun endsAtItsLimits() {
        assertEquals(listOf("Versuche"), DriveSearch(maxHits = 1).run("versuch", ::list).also { assertFalse(it.complete) }.names())
        assertTrue("exactly as many as there are", DriveSearch(maxHits = 3).run("versuch", ::list).complete)
        assertFalse(DriveSearch(maxFolders = 2).run("versuch", ::list).complete)
        var clock = 0L
        val late = DriveSearch(maxMillis = 10, now = { clock }).run("versuch") { list(it).also { clock += 6 } }
        assertEquals(listOf("Versuche", "Physik/Versuch 1.txt"), late.names())
        assertFalse(late.complete)
        // A link that leads to the folder it lies in.
        val loop = DriveSearch().run("x") { listOf(DriveEntry(it.child("x"), true, 0, null, null)) }
        assertEquals(20, loop.entries.size)
    }

    @Test
    fun aFolderThatDoesNotOpenEndsNothingButASignOutDoes() {
        fun search(problem: DriveProblem, at: String) =
            DriveSearch().run("versuch") { if ("$it" == at) throw DriveException(problem) else list(it) }
        assertEquals(listOf("Versuche"), search(DriveProblem.DENIED, "Physik").also { assertTrue(it.complete) }.names())
        assertFalse(search(DriveProblem.UNREACHABLE, "Physik").complete)
        assertEquals(DriveProblem.CLOSED, problem { search(DriveProblem.CLOSED, "Physik") })
        assertEquals(DriveProblem.DENIED, problem { search(DriveProblem.DENIED, "") })
    }
}
