// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit

/** [complete] is false when a limit ended the search, or a part of the drive did not answer. */
public class DriveFindings(public val entries: List<DriveEntry>, public val complete: Boolean)

/**
 * Looks for names in a drive and its folders, the nearest first. Neither SMB nor every WebDAV server can search, so
 * this walks from folder to folder, within limits.
 */
public class DriveSearch(
    private val maxHits: Int = 200,
    private val maxFolders: Int = 2_000,
    private val maxMillis: Long = 15_000,
    private val now: () -> Long = { TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) },
) {
    /**
     * [list] is called once for each folder, so a sign-out can come in between: it then throws [DriveProblem.CLOSED],
     * and so does this. A folder that must not be read is left out.
     */
    public fun run(words: String, list: (DrivePath) -> List<DriveEntry>): DriveFindings {
        val wanted = plain(words.trim())
        if (wanted.isEmpty()) return DriveFindings(emptyList(), complete = true)
        val end = now() + maxMillis
        val found = ArrayList<DriveEntry>()
        val folders = ArrayDeque(listOf(DrivePath.ROOT))
        var looked = 0
        while (folders.isNotEmpty()) {
            if (looked >= maxFolders || now() >= end) return DriveFindings(found, complete = false)
            val folder = folders.removeFirst()
            looked++
            val entries = try {
                list(folder)
            } catch (e: DriveException) {
                when {
                    folder.isRoot || e.problem == DriveProblem.CLOSED -> throw e
                    e.problem == DriveProblem.DENIED || e.problem == DriveProblem.NOT_FOUND -> continue
                    else -> return DriveFindings(found, complete = false)
                }
            }
            for (entry in entries) {
                if (entry.name.startsWith(".")) continue
                if (wanted in plain(entry.name)) {
                    if (found.size == maxHits) return DriveFindings(found, complete = false)
                    found += entry
                }
                // A link can lead to a folder above it. The way down ends in any case.
                if (entry.isFolder && entry.path.names.size < MAX_DEPTH) folders += entry.path
            }
        }
        return DriveFindings(found, complete = true)
    }

    /** "Ü" of a Mac is two characters, that of a tablet is one. */
    private fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(Locale.ROOT)

    private companion object {
        const val MAX_DEPTH = 20
    }
}
