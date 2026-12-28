package io.github.wi_wissen.goldfish.apps

import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * What an APK says about itself. Read here and not by Android, because Android reads no single part of an app: [split]
 * is the name of such a part, null for the app itself. Whether it is genuine is checked by Android when it installs.
 */
data class ApkManifest(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val split: String?,
    val minSdk: Int,
) {
    companion object {
        private const val STRINGS = 0x0001
        private const val RESOURCES = 0x0180
        private const val ELEMENT = 0x0102
        private const val MAX_STRINGS = 200_000
        private const val NONE = -1
        private const val TEXT = 0x03

        /** The attributes of Android that count here, by their number. */
        private val NAMES = mapOf(0x0101021b to "versionCode", 0x01010576 to "versionCodeMajor", 0x0101021c to "versionName", 0x0101020c to "minSdkVersion")
        private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

        /** Throws [IOException] for anything that is no manifest of an app. */
        fun parse(bytes: ByteArray): ApkManifest {
            try {
                return read(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN))
            } catch (e: RuntimeException) { // every position comes from the file
                throw IOException("no manifest", e)
            }
        }

        /** Never more than [most] bytes, whatever the file says about its size. */
        fun parse(input: InputStream, most: Int = 8 * 1024 * 1024): ApkManifest {
            val bytes = input.readNBytesCompat(most + 1)
            if (bytes.size > most) throw IOException("manifest too large")
            return parse(bytes)
        }

        private fun InputStream.readNBytesCompat(most: Int): ByteArray {
            val result = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            while (result.size() < most) {
                val count = read(buffer, 0, minOf(buffer.size, most - result.size()))
                if (count < 0) break
                result.write(buffer, 0, count)
            }
            return result.toByteArray()
        }

        private fun read(data: ByteBuffer): ApkManifest {
            require(data.short(0) == 0x0003)
            var at = data.short(2)
            var strings = emptyList<String>()
            var resources = IntArray(0)
            var root: Map<String, Any>? = null
            var minSdk = 1
            while (at + 8 <= data.limit()) {
                val kind = data.short(at)
                val header = data.short(at + 2)
                val size = data.getInt(at + 4)
                require(size >= 8 && size <= data.limit() - at)
                when (kind) {
                    STRINGS -> strings = strings(data, at, size)
                    RESOURCES -> resources = IntArray((size - header) / 4) { data.getInt(at + header + 4 * it) }
                    ELEMENT -> {
                        val (name, values) = element(data, at + header, strings, resources)
                        if (root == null) {
                            require(name == "manifest")
                            root = values
                        } else if (name == "uses-sdk") {
                            minSdk = values["minSdkVersion"] as? Int ?: 1
                            break
                        }
                    }
                }
                at += size
            }
            val values = checkNotNull(root)
            val packageName = values["package"] as String
            require(packageName.length <= 255 && PACKAGE.matches(packageName))
            val major = (values["versionCodeMajor"] as? Int ?: 0).toLong()
            return ApkManifest(
                packageName = packageName,
                versionCode = (major shl 32) or ((values["versionCode"] as? Int ?: 0).toLong() and 0xffffffffL),
                versionName = values["versionName"]?.toString().orEmpty().filterNot(Char::isISOControl).take(100),
                split = (values["split"] as? String)?.ifEmpty { null },
                minSdk = minSdk,
            )
        }

        private fun ByteBuffer.short(at: Int): Int = getShort(at).toInt() and 0xffff

        private fun element(data: ByteBuffer, at: Int, strings: List<String>, resources: IntArray): Pair<String, Map<String, Any>> {
            val name = strings[data.getInt(at + 4)]
            val first = data.short(at + 8)
            val step = data.short(at + 10)
            val values = HashMap<String, Any>()
            repeat(data.short(at + 12)) { index ->
                val here = at + first + index * step
                val key = data.getInt(here + 4)
                val raw = data.getInt(here + 8)
                val value = data.getInt(here + 16)
                val text = when {
                    raw != NONE -> strings[raw]
                    data.get(here + 15).toInt() == TEXT -> strings[value]
                    else -> null
                }
                // A name of Android itself counts only by its number, any other one only by its text.
                val known = resources.getOrNull(key)?.let(NAMES::get)
                if (known != null || resources.getOrElse(key) { 0 } == 0) values[known ?: strings[key]] = text?.takeIf { known == null || known == "versionName" } ?: value
            }
            return name to values
        }

        private fun strings(data: ByteBuffer, at: Int, size: Int): List<String> {
            val count = data.getInt(at + 8)
            val isUtf8 = data.getInt(at + 16) and 0x100 != 0
            val start = at + data.getInt(at + 20)
            val end = at + size
            require(count in 0..minOf(MAX_STRINGS, size / 4))
            return List(count) { index ->
                var from = start + data.getInt(at + 28 + 4 * index)
                if (isUtf8) {
                    from += if (data.get(from) < 0) 2 else 1 // the length in characters, not needed
                    val high = data.get(from).toInt()
                    val length = if (high < 0) ((high and 0x7f) shl 8) or (data.get(from + 1).toInt() and 0xff) else high
                    text(data, from + if (high < 0) 2 else 1, length, end, Charsets.UTF_8)
                } else {
                    val high = data.short(from)
                    val length = if (high and 0x8000 != 0) ((high and 0x7fff) shl 16) or data.short(from + 2) else high
                    text(data, from + if (high and 0x8000 != 0) 4 else 2, Math.multiplyExact(length, 2), end, Charsets.UTF_16LE)
                }
            }
        }

        private fun text(data: ByteBuffer, from: Int, length: Int, end: Int, charset: java.nio.charset.Charset): String {
            require(from >= 0 && length >= 0 && length <= end - from)
            return String(data.array(), data.arrayOffset() + from, length, charset)
        }
    }
}
