// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

/**
 * Deletes a folder with its content, but never what a link in it points to: that belongs to somebody else.
 *
 * Windows marks a junction or symbolic link, and deleting it removes only the link. Samba follows a symbolic link
 * itself and shows a plain folder; only the numbers of the folders tell. Its ".." is then not the folder it lies
 * in, or a folder beside it has the same number. Samba refuses to delete such a link while its target is not empty,
 * and that is where it ends: better a link that stays than files that are gone.
 */
internal class FolderRemoval(private val share: Share) {
    interface Share {
        /** "." and ".." included. [Item.id] 0: the server does not say. */
        fun list(folder: String): List<Item>

        /** What [name] is itself, without following it. */
        fun look(name: String): Item

        /** Deletes [name] itself: a file, a link or an empty folder. */
        fun delete(name: String)
    }

    class Item(val name: String, val isFolder: Boolean, val isLink: Boolean, val id: Long)

    fun remove(name: String) {
        val item = share.look(name)
        val beside = if (item.isFolder && !item.isLink) share.list(name.substringBeforeLast('\\', "")) else emptyList()
        remove(name, item, beside)
    }

    private fun remove(name: String, item: Item, beside: List<Item>) {
        if (item.isFolder && !item.isLink) {
            val content = share.list(name)
            if (!isElsewhere(item, content, beside)) {
                for (child in content) if (child.name != "." && child.name != "..") remove("$name\\${child.name}", child, content)
            }
        }
        share.delete(name)
    }

    private fun isElsewhere(folder: Item, content: List<Item>, beside: List<Item>): Boolean {
        val own = content.numberOf(".")
        if (own == 0L) return false
        val above = content.numberOf("..")
        val lies = beside.numberOf(".")
        // A server that does not know the number of ".." says 0 or repeats the folder's own.
        if (above != 0L && above != own && lies != 0L && above != lies) return true
        return beside.any { it.isFolder && it.id == own && !it.name.equals(folder.name, ignoreCase = true) && it.name != ".." }
    }

    private fun List<Item>.numberOf(name: String) = firstOrNull { it.name == name }?.id ?: 0
}
