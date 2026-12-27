package io.github.wi_wissen.goldfish.reset

import android.content.ContentResolver
import android.content.Context
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * Android keeps a list of pictures and files for all apps: names, times, places. On Android 11 what an app with access
 * to all files deletes stays in there (measured), so the reset takes out what is no longer on the storage.
 */
class MediaList(private val context: Context, private val root: File = Environment.getExternalStorageDirectory()) {
    fun forgetDeleted() {
        val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        gone().chunked(BATCH).forEach { ids ->
            val which = Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns._ID} IN (${ids.joinToString()})")
                everything()
            }
            context.contentResolver.delete(files, which)
        }
        check(gone().isEmpty()) { "entries left" }
    }

    private fun gone(): List<Long> {
        val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        @Suppress("DEPRECATION") // the path is what the reset knows
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATA)
        val found = mutableListOf<Long>()
        context.contentResolver.query(files, columns, Bundle().apply { everything() }, null)?.use { rows ->
            while (rows.moveToNext()) {
                val file = File(rows.getString(1) ?: continue)
                // What apps keep under Android/data nobody else can look into, so it only seems to be missing.
                if (!file.startsWith(File(root, "Android")) && !file.exists()) found += rows.getLong(0)
            }
        }
        return found
    }

    /** Also what lies in the bin or was never finished. */
    private fun Bundle.everything() {
        putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
    }

    private companion object {
        const val BATCH = 500
    }
}
