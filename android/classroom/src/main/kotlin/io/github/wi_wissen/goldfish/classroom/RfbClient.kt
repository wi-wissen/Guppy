// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * The client's side of one RFB connection. [run] reads until the connection ends and calls [onFrame] after each
 * complete picture. The server is not trusted: every size is checked before memory is used for it, and nothing
 * is painted outside the picture.
 */
internal class RfbClient(
    input: InputStream,
    private val output: OutputStream,
    private val jpeg: JpegCodec,
    private val onFrame: (Frame) -> Unit,
) {
    private val input = DataInputStream(BufferedInputStream(input, 64 * 1024))
    private val inflaters = arrayOfNulls<Inflater>(4)
    private val chunk = ByteArray(16 * 1024)
    private var pixels: IntArray? = null

    @Volatile var width = 0
        private set

    @Volatile var height = 0
        private set

    /** The server takes QEMU extended key events. */
    @Volatile var takesKeycodes = false
        private set

    var name = ""
        private set
    private var complete = false
    private var fullRequested = false

    fun run() {
        try {
            handshake()
            while (true) {
                when (val kind = input.read()) {
                    -1 -> return
                    0 -> update()
                    2 -> Unit                    // Bell
                    3 -> {
                        input.readLimited(3, 3, "padding")
                        input.readLimited(input.readInt(), Rfb.MAX_CUT_TEXT, "clipboard text")
                    }
                    else -> throw ProtocolException("unexpected message $kind")
                }
            }
        } finally {
            inflaters.forEach { it?.end() }
        }
    }

    private fun handshake() {
        Rfb.version(input.readLimited(12, 12, "version"))
        send(Rfb.VERSION)
        val count = input.readUnsignedByte()
        if (count == 0) throw ProtocolException("refused")
        if (1.toByte() !in input.readLimited(count, 255, "security types")) throw ProtocolException("the server wants a password")
        send(byteArrayOf(1))
        if (input.readInt() != 0) throw ProtocolException("security failed")
        send(byteArrayOf(1))                     // ClientInit: shared
        val width = input.readUnsignedShort()
        val height = input.readUnsignedShort()
        if (!input.readLimited(16, 16, "pixel format").contentEquals(Rfb.PIXEL_FORMAT)) {
            throw ProtocolException("unexpected pixel format")
        }
        name = cleanText(String(input.readLimited(input.readInt(), 1024, "name"), Charsets.UTF_8), 64)
        resize(width, height)
        val encodings = Bytes().u8(2).u8(0).u16(ENCODINGS.size)
        ENCODINGS.forEach(encodings::s32)
        send(encodings.toByteArray())
        request(false)
    }

    private fun update() {
        input.readUnsignedByte()
        var resized = false
        var painted = false
        // A picture is painted once, with room for a server that overlaps rectangles; not again and again.
        var room = 4L * Rfb.MAX_PIXELS
        repeat(input.readUnsignedShort()) {
            val x = input.readUnsignedShort()
            val y = input.readUnsignedShort()
            val w = input.readUnsignedShort()
            val h = input.readUnsignedShort()
            when (val encoding = input.readInt()) {
                Rfb.DESKTOP_SIZE -> { resize(w, h); resized = true }
                Rfb.QEMU_KEY -> takesKeycodes = true
                Rfb.RAW, Rfb.TIGHT -> {
                    if (x + w > width || y + h > height) throw ProtocolException("rectangle outside the picture")
                    room -= w.toLong() * h
                    if (room < 0) throw ProtocolException("too much in one update")
                    if (w > 0 && h > 0) {
                        val target = pixels ?: IntArray(width * height).also { it.fill(OPAQUE); pixels = it }
                        if (encoding == Rfb.RAW) raw(target, x, y, w, h) else tight(target, x, y, w, h)
                    }
                    painted = true
                }
                else -> throw ProtocolException("unexpected encoding $encoding")
            }
        }
        if (painted && !resized && !complete && fullRequested) complete = true
        val picture = pixels
        if (complete && painted && picture != null) onFrame(Frame(picture.copyOf(), width, height))
        request(!resized)
    }

    private fun resize(width: Int, height: Int) {
        if (width !in 1..Frame.MAX_SIDE || height !in 1..Frame.MAX_SIDE || width.toLong() * height > Rfb.MAX_PIXELS) {
            throw ProtocolException("a picture of $width x $height")
        }
        this.width = width
        this.height = height
        pixels = null
        complete = false
    }

    private fun raw(target: IntArray, x: Int, y: Int, w: Int, h: Int) {
        val row = ByteArray(w * 4)
        for (line in y until y + h) {
            input.readFully(row)
            var from = 0
            for (at in line * width + x until line * width + x + w) {
                target[at] = OPAQUE or (row[from + 2].toInt() and 0xff shl 16) or
                    (row[from + 1].toInt() and 0xff shl 8) or (row[from].toInt() and 0xff)
                from += 4
            }
        }
    }

    private fun rgb(data: ByteArray, at: Int): Int = OPAQUE or (data[at].toInt() and 0xff shl 16) or
        (data[at + 1].toInt() and 0xff shl 8) or (data[at + 2].toInt() and 0xff)

    private fun compactLength(): Int {
        var result = 0
        for (index in 0..2) {
            val byte = input.readUnsignedByte()
            result = result or ((if (index < 2) byte and 0x7f else byte) shl 7 * index)
            if (byte and 0x80 == 0) break
        }
        return result
    }

    private fun tight(target: IntArray, x: Int, y: Int, w: Int, h: Int) {
        val control = input.readUnsignedByte()
        for (stream in 0..3) if (control and (1 shl stream) != 0) inflaters[stream]?.reset()
        val method = control ushr 4
        when {
            method == 0x8 -> {
                val colour = rgb(input.readLimited(3, 3, "colour"), 0)
                for (line in y until y + h) target.fill(colour, line * width + x, line * width + x + w)
            }
            method == 0x9 -> jpeg(target, x, y, w, h)
            method and 0x8 != 0 -> throw ProtocolException("unsupported Tight method")
            else -> {
                val filter = if (method and 0x4 != 0) input.readUnsignedByte() else 0
                val palette = when (filter) {
                    0 -> null
                    1 -> {
                        val colours = input.readUnsignedByte() + 1
                        if (colours == 2) throw ProtocolException("one-bit palettes are not supported")
                        val table = input.readLimited(colours * 3, 768, "palette")
                        IntArray(256) { if (it < colours) rgb(table, it * 3) else OPAQUE }
                    }
                    else -> throw ProtocolException("unsupported Tight filter $filter")
                }
                pixels(target, x, y, w, h, method and 0x3, palette)
            }
        }
    }

    private fun jpeg(target: IntArray, x: Int, y: Int, w: Int, h: Int) {
        val data = input.readLimited(compactLength(), MAX_JPEG, "JPEG")
        val header = ImageHeader.read(data)
        if (header == null || !header.jpeg || header.width != w || header.height != h) {
            throw ProtocolException("JPEG of the wrong size")
        }
        val picture = jpeg.decode(data, w, h)
        if (picture == null || picture.size != w * h) throw ProtocolException("damaged JPEG")
        for (line in 0 until h) for (column in 0 until w) {
            target[(y + line) * width + x + column] = picture[line * w + column] or OPAQUE
        }
    }

    private fun pixels(target: IntArray, x: Int, y: Int, w: Int, h: Int, stream: Int, palette: IntArray?) {
        val row = ByteArray(if (palette == null) w * 3 else w)
        val plain = row.size.toLong() * h < 12
        val inflater = if (plain) null else inflaters[stream] ?: Inflater().also { inflaters[stream] = it }
        var left = if (plain) 0 else compactLength()

        /** Gives the inflater more of the rectangle's bytes; false when there are none. */
        fun more(): Boolean {
            if (left == 0) return false
            val count = input.read(chunk, 0, minOf(left, chunk.size))
            if (count < 0) throw EOFException()
            left -= count
            inflater!!.setInput(chunk, 0, count)
            return true
        }

        fun fill(buffer: ByteArray) {
            if (inflater == null) return input.readFully(buffer)
            var got = 0
            while (got < buffer.size) {
                val count = inflater.inflate(buffer, got, buffer.size - got)
                got += count
                if (count == 0 && (inflater.finished() || inflater.needsDictionary() || !inflater.needsInput() || !more())) {
                    throw ProtocolException("zlib data of the wrong size")
                }
            }
        }

        try {
            for (line in y until y + h) {
                fill(row)
                var from = 0
                for (at in line * width + x until line * width + x + w) {
                    if (palette != null) target[at] = palette[row[from++].toInt() and 0xff]
                    else { target[at] = rgb(row, from); from += 3 }
                }
            }
            if (inflater != null) {
                // The end of the block belongs to the stream; it must not bring any more data.
                val rest = ByteArray(1)
                do {
                    if (inflater.inflate(rest) > 0) throw ProtocolException("zlib data of the wrong size")
                } while (more())
            }
        } catch (_: DataFormatException) {
            throw ProtocolException("damaged zlib data")
        }
    }

    // --- To the server

    @Synchronized
    private fun send(data: ByteArray) {
        output.write(data)
        output.flush()
    }

    private fun request(incremental: Boolean) {
        fullRequested = !incremental
        send(Bytes().u8(3).u8(if (incremental) 1 else 0).u16(0).u16(0).u16(width).u16(height).toByteArray())
    }

    fun key(down: Boolean, keysym: Int) =
        send(Bytes().u8(4).u8(if (down) 1 else 0).u16(0).s32(keysym).toByteArray())

    fun pointer(mask: Int, x: Int, y: Int) {
        if (width == 0) return
        send(Bytes().u8(5).u8(mask).u16(x.coerceIn(0, width - 1)).u16(y.coerceIn(0, height - 1)).toByteArray())
    }

    private companion object {
        const val MAX_JPEG = 4 * 1024 * 1024

        /** The last one: JPEG quality level 8. */
        val ENCODINGS = intArrayOf(Rfb.TIGHT, Rfb.RAW, Rfb.DESKTOP_SIZE, Rfb.QEMU_KEY, -24)
    }
}
