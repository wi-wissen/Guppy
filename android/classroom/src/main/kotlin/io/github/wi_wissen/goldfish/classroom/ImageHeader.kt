// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

/** The size of a picture from the network, read from its header before anything decodes it. */
internal class ImageHeader(val width: Int, val height: Int, val jpeg: Boolean) {
    companion object {
        /** null: not a JPEG, PNG or WebP. */
        fun read(data: ByteArray): ImageHeader? {
            val header = when {
                starts(data, 0, 0xff, 0xd8, 0xff) -> jpeg(data)
                starts(data, 0, 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a) && data.size >= 24 &&
                    text(data, 12) == "IHDR" -> ImageHeader(be32(data, 16), be32(data, 20), false)
                data.size >= 30 && text(data, 0) == "RIFF" && text(data, 8) == "WEBP" -> webp(data)
                else -> null
            }
            return header?.takeIf { it.width > 0 && it.height > 0 }
        }

        private fun u8(data: ByteArray, at: Int) = data[at].toInt() and 0xff
        private fun be16(data: ByteArray, at: Int) = u8(data, at) shl 8 or u8(data, at + 1)
        private fun le16(data: ByteArray, at: Int) = u8(data, at + 1) shl 8 or u8(data, at)
        private fun be32(data: ByteArray, at: Int) = be16(data, at) shl 16 or be16(data, at + 2)
        private fun text(data: ByteArray, at: Int) = String(data, at, 4, Charsets.ISO_8859_1)
        private fun starts(data: ByteArray, at: Int, vararg bytes: Int) =
            data.size >= at + bytes.size && bytes.indices.all { u8(data, at + it) == bytes[it] }

        private fun jpeg(data: ByteArray): ImageHeader? {
            var at = 2
            while (at + 9 <= data.size) {
                if (u8(data, at) != 0xff) return null
                val marker = u8(data, at + 1)
                when {
                    marker == 0xff -> at++                                   // padding
                    marker == 0x01 || marker in 0xd0..0xd7 -> at += 2        // without a length
                    // SOF0..SOF15 but DHT, JPG and DAC
                    marker in 0xc0..0xcf && marker != 0xc4 && marker != 0xc8 && marker != 0xcc ->
                        return ImageHeader(be16(data, at + 7), be16(data, at + 5), true)
                    marker == 0xd8 || marker == 0xd9 || marker == 0xda -> return null
                    else -> at += 2 + be16(data, at + 2).also { if (it < 2) return null }
                }
            }
            return null
        }

        private fun webp(data: ByteArray): ImageHeader? = when (text(data, 12)) {
            "VP8 " -> if (starts(data, 23, 0x9d, 0x01, 0x2a)) {
                ImageHeader(le16(data, 26) and 0x3fff, le16(data, 28) and 0x3fff, false)
            } else {
                null
            }
            "VP8L" -> if (u8(data, 20) == 0x2f) {
                val bits = le16(data, 21) or (le16(data, 23) shl 16)
                ImageHeader((bits and 0x3fff) + 1, (bits ushr 14 and 0x3fff) + 1, false)
            } else {
                null
            }
            "VP8X" -> ImageHeader(
                (le16(data, 24) or (u8(data, 26) shl 16)) + 1, (le16(data, 27) or (u8(data, 29) shl 16)) + 1, false,
            )
            else -> null
        }
    }
}
