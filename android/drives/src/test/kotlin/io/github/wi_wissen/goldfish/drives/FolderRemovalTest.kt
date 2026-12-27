// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

import io.github.wi_wissen.goldfish.drives.FolderRemoval.Item
import org.junit.Assert.assertEquals
import org.junit.Test

/** The kinds of servers no test here can start: Windows with its junctions, and one that has no numbers. */
class FolderRemovalTest {
    private class Tree(private val entries: Map<String, Item>, private val numbers: Boolean = true) : FolderRemoval.Share {
        val deleted = ArrayList<String>()
        private fun id(name: String) = if (numbers) entries[name]?.id ?: ROOT else 0
        override fun look(name: String) = entries.getValue(name)
        override fun list(folder: String): List<Item> {
            val real = if (folder == "a\\junction") "elsewhere" else folder
            return listOf(Item(".", true, false, id(real)), Item("..", true, false, id(real.substringBeforeLast('\\', "")))) +
                entries.filterKeys { it !in deleted && it.isNotEmpty() && it.substringBeforeLast('\\', "") == real }.values
        }
        override fun delete(name: String) {
            deleted += name
        }
    }

    private fun tree(numbers: Boolean = true, link: Boolean = true) = Tree(
        listOf(
            Triple("a", true, 2L), Triple("a\\b", true, 3L), Triple("a\\b\\1.txt", false, 4L), Triple("a\\junction", true, 5L),
            Triple("a\\2.txt", false, 6L), Triple("elsewhere", true, 7L), Triple("elsewhere\\theirs.txt", false, 8L),
        ).associate { (path, folder, id) ->
            path to Item(path.substringAfterLast('\\'), folder, link && path == "a\\junction", if (numbers) id else 0)
        },
        numbers,
    )

    @Test
    fun ofAJunctionOnlyTheLinkGoes() {
        for (numbers in listOf(true, false)) {
            val tree = tree(numbers)
            FolderRemoval(tree).remove("a")
            assertEquals(setOf("a\\b\\1.txt", "a\\b", "a\\junction", "a\\2.txt", "a"), tree.deleted.toSet())
            assertEquals("the folder at last", "a", tree.deleted.last())
        }
        val tree = tree()
        FolderRemoval(tree).remove("a\\junction")
        assertEquals(listOf("a\\junction"), tree.deleted)
    }

    @Test
    fun aLinkWithoutAMarkIsKnownByItsNumbers() {
        val tree = tree(link = false)
        FolderRemoval(tree).remove("a")
        assertEquals(emptyList<String>(), tree.deleted.filter { "theirs" in it })
    }

    private companion object {
        const val ROOT = 1L
    }
}
