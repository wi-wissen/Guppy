package io.github.wi_wissen.goldfish

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Files with apps as the tests need them. Nothing is signed. */
object ApkFiles {
    fun zip(vararg entries: Pair<String, ByteArray>, stored: Boolean = false): ByteArray = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(
                    ZipEntry(name).apply {
                        if (stored) {
                            method = ZipEntry.STORED
                            size = content.size.toLong()
                            compressedSize = size
                            crc = CRC32().apply { update(content) }.value
                        }
                    },
                )
                zip.write(content)
                zip.closeEntry()
            }
        }
    }.toByteArray()

    fun apk(name: String = "org.example.app", version: Int = 7, split: String? = null, minSdk: Int = 23, vararg more: Pair<String, ByteArray>): ByteArray =
        zip("AndroidManifest.xml" to manifest(name, version, split, minSdk), *more)

    fun File.with(bytes: ByteArray) = apply { writeBytes(bytes) }

    /** A binary manifest with the few attributes that count, as aapt2 writes it. */
    fun manifest(name: String, version: Int, split: String? = null, minSdk: Int = 23, utf8: Boolean = false): ByteArray {
        // Names of Android's own attributes come first, each with its number in the second list.
        val strings = listOfNotNull("versionCode", "versionName", "minSdkVersion", "manifest", "uses-sdk", "package", "split", name, "1.$version", split)
        fun at(text: String) = strings.indexOf(text)
        fun text(key: String, value: String) = listOf(-1, at(key), at(value), 0x03000008, at(value))
        fun number(key: String, value: Int) = listOf(-1, at(key), -1, 0x10000008, value)
        fun element(tag: String, attributes: List<List<Int>>) = chunk(0x0102, 16, ints(1, -1)) {
            ints(-1, at(tag)) + shorts(20, 20, attributes.size, 0, 0, 0) + attributes.fold(ByteArray(0)) { all, it -> all + ints(*it.toIntArray()) }
        }
        val pool = strings.map { if (utf8) byteArrayOf(it.length.toByte(), it.toByteArray().size.toByte()) + it.toByteArray() + 0 else shorts(it.length) + it.toByteArray(Charsets.UTF_16LE) + shorts(0) }
        val starts = pool.runningFold(0) { sum, it -> sum + it.size }.dropLast(1)
        val body = pool.fold(ByteArray(0)) { all, it -> all + it }.let { it + ByteArray((4 - it.size % 4) % 4) }
        val chunks = chunk(0x0001, 28, ints(strings.size, 0, if (utf8) 0x100 else 0, 28 + 4 * strings.size, 0)) { ints(*starts.toIntArray()) + body } +
            chunk(0x0180, 8) { ints(0x0101021b, 0x0101021c, 0x0101020c) } +
            element("manifest", listOfNotNull(number("versionCode", version), text("versionName", "1.$version"), text("package", name), split?.let { text("split", it) })) +
            element("uses-sdk", listOf(number("minSdkVersion", minSdk)))
        return shorts(0x0003, 8) + ints(8 + chunks.size) + chunks
    }

    private fun chunk(kind: Int, header: Int, more: ByteArray = ByteArray(0), content: () -> ByteArray): ByteArray =
        content().let { shorts(kind, header) + ints(8 + more.size + it.size) + more + it }

    private fun ints(vararg values: Int): ByteArray = ByteBuffer.allocate(4 * values.size).order(ByteOrder.LITTLE_ENDIAN).apply { values.forEach(::putInt) }.array()
    private fun shorts(vararg values: Int): ByteArray = ByteBuffer.allocate(2 * values.size).order(ByteOrder.LITTLE_ENDIAN).apply { values.forEach { putShort(it.toShort()) } }.array()
}
