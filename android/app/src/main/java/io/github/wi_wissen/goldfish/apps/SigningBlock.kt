package io.github.wi_wissen.goldfish.apps

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The part of an APK that names its signer and the hash of everything else (APK Signature Scheme v2 and later).
 *
 * An app from F-Droid without `signer` in `android.json` that is not installed yet has nothing its signer could be
 * compared with. If such a file came from a cache, this block, a few kilobytes, is read from the publisher itself, over
 * HTTPS with the certificates of the system. The signer it names must be the one Android reports after it has checked
 * the complete file, and the block, with the hash of the contents, must be the same.
 */
object SigningBlock {
    private const val MAGIC = "APK Sig Block 42"
    private const val MAX_BLOCK = 4 * 1024 * 1024
    private val SCHEMES = setOf(0x7109871a, 0xf05368c0.toInt(), 0x1b93ad61)

    class Block(val start: Long, val total: Long, val bytes: ByteArray)

    /** Null if the file has none, for example an app with the old signature only. */
    fun of(apk: File): Block? = RandomAccessFile(apk, "r").use { file ->
        val total = file.length()
        val tail = ByteArray(minOf(total, 65_557L).toInt())
        file.seek(total - tail.size)
        file.readFully(tail)
        val end = (tail.size - 22 downTo 0).firstOrNull { little(tail, it).int == 0x06054b50 } ?: return null
        val directory = little(tail, end + 16).int.toLong() and 0xffffffffL
        if (directory < 32 || directory > total) return null
        val footer = ByteArray(24)
        file.seek(directory - 24)
        file.readFully(footer)
        val length = little(footer, 0).long
        if (footer.copyOfRange(8, 24).decodeToString() != MAGIC || length !in 24..MAX_BLOCK || length + 8 > directory) return null
        val bytes = ByteArray(length.toInt() + 8)
        file.seek(directory - bytes.size)
        file.readFully(bytes)
        if (signers(bytes).isNotEmpty()) Block(directory - bytes.size, total, bytes) else null
    }

    /** The SHA-256 of the certificates that signed, as the block names them. Empty for one that is not understood. */
    fun signers(block: ByteArray): Set<String> = try {
        buildSet {
            var at = 8
            while (at + 12 <= block.size - 24) {
                val size = little(block, at).long
                if (size < 4 || size > block.size - 24 - at - 8) return emptySet()
                if (little(block, at + 8).int in SCHEMES) {
                    val signers = part(ByteBuffer.wrap(block, at + 12, size.toInt() - 4).slice())
                    while (signers.hasRemaining()) {
                        val signed = part(part(signers))
                        part(signed) // the hashes of the contents
                        val certificate = part(part(signed))
                        add(AndroidPackages.sha256(ByteArray(certificate.remaining()).also(certificate::get)))
                    }
                }
                at += 8 + size.toInt()
            }
        }
    } catch (_: BufferUnderflowException) {
        emptySet()
    }

    /** The next part of [from], with its length in front. */
    private fun part(from: ByteBuffer): ByteBuffer {
        val length = from.order(ByteOrder.LITTLE_ENDIAN).int
        if (length < 0 || length > from.remaining()) throw BufferUnderflowException()
        val part = from.slice()
        part.limit(length)
        from.position(from.position() + length)
        return part
    }

    private fun little(bytes: ByteArray, at: Int): ByteBuffer = ByteBuffer.wrap(bytes, at, bytes.size - at).order(ByteOrder.LITTLE_ENDIAN)

    /**
     * Whether [apk], for which Android reports [signers], is the file the publisher has at [url]. Throws [IOException]
     * if the publisher does not answer.
     */
    suspend fun isPublishers(apk: File, signers: Set<String>, publisher: Downloads, url: String): Boolean {
        val here = of(apk) ?: return false
        val there = publisher.range(url, here.start, here.bytes.size) ?: return false
        val named = signers(there.bytes)
        return named.isNotEmpty() && signers.containsAll(named) && there.start == here.start && there.total == here.total && there.bytes.contentEquals(here.bytes)
    }
}
