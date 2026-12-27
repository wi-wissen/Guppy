package io.github.wi_wissen.goldfish.apps

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

/** Reads the names in an APK (a ZIP file) from its end, without loading the whole file. */
object ApkContents {
    private const val TAIL = 64 * 1024
    private const val MAX_DIRECTORY = 8 * 1024 * 1024
    private const val END_SIGNATURE = 0x06054b50
    private const val ENTRY_SIGNATURE = 0x02014b50

    /** The processor types the APK has code for; empty: it runs on every one; null: unknown. */
    suspend fun abis(downloads: Downloads, url: String): Set<String>? {
        val tail = downloads.range(url, null, TAIL) ?: return null
        val end = findEnd(tail.bytes) ?: return null
        val directory = if (end.offset >= tail.start) {
            tail.bytes.copyOfRange((end.offset - tail.start).toInt(), tail.bytes.size)
        } else {
            if (end.size > MAX_DIRECTORY) return null
            downloads.range(url, end.offset, end.size.toInt())?.bytes ?: return null
        }
        return abisOf(names(directory) ?: return null)
    }

    /** The same for a file on the tablet. Empty as well where it cannot be read: Android decides then. */
    fun abis(apk: File): Set<String> = try {
        ZipFile(apk).use { zip -> abisOf(zip.entries().asSequence().map { it.name }.toList()) }
    } catch (_: IOException) {
        emptySet()
    }

    fun abisOf(names: List<String>): Set<String> =
        names.filter { it.startsWith("lib/") && it.count { c -> c == '/' } == 2 }.map { it.split('/')[1] }.toSet()

    private class End(val offset: Long, val size: Long)

    private fun findEnd(bytes: ByteArray): End? {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (at in bytes.size - 22 downTo 0) {
            if (buffer.getInt(at) == END_SIGNATURE) {
                return End(buffer.getInt(at + 16).toLong() and 0xffffffffL, buffer.getInt(at + 12).toLong() and 0xffffffffL)
            }
        }
        return null
    }

    private fun names(directory: ByteArray): List<String>? {
        val buffer = ByteBuffer.wrap(directory).order(ByteOrder.LITTLE_ENDIAN)
        val names = mutableListOf<String>()
        var at = 0
        while (at + 46 <= directory.size && buffer.getInt(at) == ENTRY_SIGNATURE) {
            val name = buffer.getShort(at + 28).toInt() and 0xffff
            val extra = buffer.getShort(at + 30).toInt() and 0xffff
            val comment = buffer.getShort(at + 32).toInt() and 0xffff
            if (at + 46 + name > directory.size) return null
            names += String(directory, at + 46, name)
            at += 46 + name + extra + comment
        }
        return names.takeIf { it.isNotEmpty() }
    }
}
