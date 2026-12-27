// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

/**
 * RFB 3.8, the part Goldfish OS speaks (goldfish_rfb.py): security type None (the SSH channel is already
 * authenticated and encrypted), 32 bits a pixel, the encodings Raw and Tight (Fill, JPEG, zlib with the copy or
 * the palette filter), the pseudo-encodings DesktopSize, JPEG quality level and QEMU Extended Key Event.
 */
internal object Rfb {
    val VERSION = "RFB 003.008\n".toByteArray(Charsets.US_ASCII)
    const val RAW = 0
    const val TIGHT = 7
    const val DESKTOP_SIZE = -223
    const val QEMU_KEY = -258

    /** JPEG quality level 0..9 */
    val QUALITY_LEVELS = -32..-23
    const val TILE = 64
    const val MAX_TIGHT_WIDTH = 2048
    const val MAX_CUT_TEXT = 1 shl 20
    const val PALETTE_MAX = 256
    const val RGB = 0xffffff

    /** The largest picture a client accepts: 4096 x 4096 pixels in any shape. */
    const val MAX_PIXELS = 4096 * 4096

    /** B, G, R, x in memory. */
    val PIXEL_FORMAT = byteArrayOf(32, 24, 0, 1, 0, -1, 0, -1, 0, -1, 16, 8, 0, 0, 0, 0)

    fun version(data: ByteArray): Int {
        val match = Regex("RFB ([0-9]{3})\\.([0-9]{3})\n").matchEntire(String(data, Charsets.ISO_8859_1))
            ?: throw ProtocolException("not RFB")
        if (match.groupValues[1] != "003") throw ProtocolException("unsupported version")
        return match.groupValues[2].toInt()
    }
}

/** Big-endian output in memory. */
internal class Bytes : ByteArrayOutputStream() {
    fun u8(value: Int) = apply { write(value) }
    fun u16(value: Int) = apply { write(value ushr 8); write(value) }
    fun s32(value: Int) = apply { u16(value ushr 16); u16(value) }
    fun setU16(at: Int, value: Int) { buf[at] = (value ushr 8).toByte(); buf[at + 1] = value.toByte() }
    fun raw(data: ByteArray) = apply { write(data, 0, data.size) }
    fun rgb(pixel: Int) = apply { write(pixel ushr 16); write(pixel ushr 8); write(pixel) }

    /** Tight's length in one to three bytes. */
    fun compact(length: Int) = apply {
        when {
            length < 0x80 -> write(length)
            length < 0x4000 -> { write(length and 0x7f or 0x80); write(length ushr 7) }
            else -> { write(length and 0x7f or 0x80); write(length ushr 7 and 0x7f or 0x80); write(length ushr 14) }
        }
    }

    fun rectangle(x: Int, y: Int, width: Int, height: Int, encoding: Int) =
        apply { u16(x); u16(y); u16(width); u16(height); s32(encoding) }
}

/** A tile of 64 x 64 pixels by its column and row. */
internal data class Tile(val column: Int, val row: Int)

/** A rectangle of tiles of one kind; the ends are exclusive. */
internal class TileRect(val column0: Int, val row0: Int, val column1: Int, var row1: Int, val photo: Boolean)

/** The tiles in which the pictures of one size differ; all of them without a previous picture. */
internal fun changedTiles(frame: Frame, previous: Frame?): List<Tile> {
    val width = frame.width
    val height = frame.height
    val new = frame.pixels
    val old = previous?.takeIf { it.width == width && it.height == height }?.pixels
    val result = ArrayList<Tile>()
    for (row in 0 until (height + Rfb.TILE - 1) / Rfb.TILE) {
        val y0 = row * Rfb.TILE
        val y1 = minOf(height, y0 + Rfb.TILE)
        for (column in 0 until (width + Rfb.TILE - 1) / Rfb.TILE) {
            val x0 = column * Rfb.TILE
            val x1 = minOf(width, x0 + Rfb.TILE)
            if (old == null || differs(new, old, width, x0, y0, x1, y1)) result += Tile(column, row)
        }
    }
    return result
}

private fun differs(new: IntArray, old: IntArray, width: Int, x0: Int, y0: Int, x1: Int, y1: Int): Boolean {
    for (y in y0 until y1) {
        for (at in y * width + x0 until y * width + x1) if ((new[at] xor old[at]) and Rfb.RGB != 0) return true
    }
    return false
}

/** Every second pixel of every second row. */
internal fun downscale(frame: Frame): Frame {
    val width = (frame.width + 1) / 2
    val height = maxOf(1, frame.height / 2)
    val pixels = IntArray(width * height)
    for (y in 0 until height) for (x in 0 until width) pixels[y * width + x] = frame.pixels[y * 2 * frame.width + x * 2]
    return Frame(pixels, width, height)
}

/**
 * Rectangles out of tiles: runs along a row of tiles of one kind, then the same columns in the rows below.
 * [tiles] in any order.
 */
internal fun mergeTiles(tiles: Map<Tile, Boolean>, maxColumns: Int): List<TileRect> {
    val result = ArrayList<TileRect>()
    var open = HashMap<Triple<Int, Int, Boolean>, TileRect>()
    for ((row, inRow) in tiles.keys.groupBy { it.row }.toSortedMap()) {
        val stillOpen = HashMap<Triple<Int, Int, Boolean>, TileRect>()
        var start = -1
        var end = -1
        var photo = false
        fun close() {
            if (start < 0) return
            val key = Triple(start, end, photo)
            val above = open[key]?.takeIf { it.row1 == row }
            if (above != null) above.row1 = row + 1
            stillOpen[key] = above ?: TileRect(start, row, end, row + 1, photo).also(result::add)
        }
        for (tile in inRow.sortedBy { it.column }) {
            val kind = tiles.getValue(tile)
            if (start >= 0 && end == tile.column && photo == kind && tile.column - start < maxColumns) {
                end++
            } else {
                close()
                start = tile.column
                end = start + 1
                photo = kind
            }
        }
        close()
        open = stillOpen
    }
    return result
}

/** The colours of a rectangle as long as they are at most 256: a small hash table without boxing. */
internal class Palette {
    private val slots = IntArray(SIZE)
    private val numbers = ShortArray(SIZE)
    val colours = IntArray(Rfb.PALETTE_MAX)
    var count = 0
        private set

    fun clear() {
        if (count > 0) numbers.fill(0)
        count = 0
    }

    private fun slot(colour: Int): Int {
        var at = colour * -0x61c88647 ushr SHIFT
        while (numbers[at] != 0.toShort() && slots[at] != colour) at = at + 1 and SIZE - 1
        return at
    }

    /** False when a 257th colour comes. */
    fun add(colour: Int): Boolean {
        val at = slot(colour)
        if (numbers[at] != 0.toShort()) return true
        if (count == colours.size) return false
        colours[count++] = colour
        slots[at] = colour
        numbers[at] = count.toShort()
        return true
    }

    fun index(colour: Int): Int = numbers[slot(colour)] - 1

    private companion object {
        const val SIZE = 1024
        const val SHIFT = 22
    }
}

/**
 * Encodes rectangles as Tight. [independent]: every rectangle resets its zlib stream, so that a picture encoded
 * once can go to clients that got different pictures before.
 */
internal class TightEncoder(private val jpeg: JpegCodec, private val independent: Boolean) : AutoCloseable {
    private val palette = Palette()
    private val streams = arrayOf(Deflater(2), Deflater(6))     // 0 copy filter, 1 palette
    private val buffer = ByteArray(32 * 1024)

    /** The update message with [tiles] of [frame]; [quality] null: no photos, everything lossless. */
    fun update(frame: Frame, tiles: Collection<Tile>, quality: Int?, before: List<ByteArray> = emptyList()): ByteArray {
        val kinds = tiles.associateWith { quality != null && isPhoto(frame, it) }
        val rects = mergeTiles(kinds, Rfb.MAX_TIGHT_WIDTH / Rfb.TILE)
        val out = Bytes()
        out.u8(0).u8(0).u16(before.size + rects.size)
        before.forEach(out::raw)
        for (rect in rects) {
            val x = rect.column0 * Rfb.TILE
            val y = rect.row0 * Rfb.TILE
            val width = minOf(frame.width, rect.column1 * Rfb.TILE) - x
            val height = minOf(frame.height, rect.row1 * Rfb.TILE) - y
            out.rectangle(x, y, width, height, Rfb.TIGHT)
            encode(out, frame, x, y, width, height, if (rect.photo) quality else null)
        }
        return out.toByteArray()
    }

    private fun isPhoto(frame: Frame, tile: Tile): Boolean {
        val x = tile.column * Rfb.TILE
        val y = tile.row * Rfb.TILE
        return !collect(frame, x, y, minOf(Rfb.TILE, frame.width - x), minOf(Rfb.TILE, frame.height - y))
    }

    /** Fills [palette]; false for more than 256 colours. */
    private fun collect(frame: Frame, x: Int, y: Int, width: Int, height: Int): Boolean {
        palette.clear()
        var last = -1
        for (row in y until y + height) {
            val start = row * frame.width + x
            for (at in start until start + width) {
                val colour = frame.pixels[at] and Rfb.RGB
                if (colour != last && !palette.add(colour)) return false
                last = colour
            }
        }
        return true
    }

    private fun encode(out: Bytes, frame: Frame, x: Int, y: Int, width: Int, height: Int, quality: Int?) {
        if (quality != null) {
            val pixels = IntArray(width * height)
            for (row in 0 until height) {
                System.arraycopy(frame.pixels, (y + row) * frame.width + x, pixels, row * width, width)
            }
            for (at in pixels.indices) pixels[at] = pixels[at] or OPAQUE
            val data = jpeg.encode(pixels, width, height, quality)
            out.u8(0x90).compact(data.size).raw(data)
            return
        }
        val few = collect(frame, x, y, width, height)
        if (few && palette.count == 1) {
            out.u8(0x80).rgb(palette.colours[0])
            return
        }
        val stream = if (few) 1 else 0
        out.u8((if (few) 0x50 else 0x00) or if (independent) 1 shl stream else 0)
        val data: ByteArray
        if (few) {
            // Two colours would be one bit a pixel; a third (unused) entry keeps it at one byte a pixel.
            val count = maxOf(3, palette.count)
            out.u8(1).u8(count - 1)
            for (at in 0 until count) out.rgb(if (at < palette.count) palette.colours[at] else 0)
            data = ByteArray(width * height)
        } else {
            data = ByteArray(width * height * 3)
        }
        var to = 0
        for (row in y until y + height) {
            val start = row * frame.width + x
            for (at in start until start + width) {
                val colour = frame.pixels[at] and Rfb.RGB
                if (few) {
                    data[to++] = palette.index(colour).toByte()
                } else {
                    data[to++] = (colour ushr 16).toByte()
                    data[to++] = (colour ushr 8).toByte()
                    data[to++] = colour.toByte()
                }
            }
        }
        compress(out, streams[stream], data)
    }

    private fun compress(out: Bytes, deflater: Deflater, data: ByteArray) {
        if (data.size < 12) {
            out.raw(data)
            return
        }
        if (independent) deflater.reset()
        val compressed = ByteArrayOutputStream()
        deflater.setInput(data)
        while (true) {
            val count = deflater.deflate(buffer, 0, buffer.size, Deflater.SYNC_FLUSH)
            compressed.write(buffer, 0, count)
            if (count < buffer.size) break
        }
        out.compact(compressed.size()).raw(compressed.toByteArray())
    }

    override fun close() = streams.forEach(Deflater::end)
}

/**
 * At most [rate] bytes a second, measured over [window] seconds, as Budget of goldfish_rfb.py: over the budget
 * one stage down (fewer pictures, lower JPEG quality, at last half the resolution), at most once a second; under
 * half of it for 5 seconds one stage up (from half the resolution: under an eighth for 10 seconds).
 */
internal class Budget(
    private val rate: Double = 125_000.0,
    private val window: Double = 2.0,
    private val clock: () -> Double = { System.nanoTime() / 1e9 },
) {
    private class Stage(val fps: Int, val quality: Int, val divisor: Int)
    private class Sent(val time: Double, val bytes: Int, val staged: Boolean)

    private val second = minOf(1.0, window)
    private var stage = 0
    private val sent = ArrayDeque<Sent>()
    private var lastSend = -1e9
    private var lastSize = 0
    private var lastChange = -1e9
    private var lowSince: Double? = null

    val quality: Int get() = STAGES[stage].quality
    val divisor: Int get() = STAGES[stage].divisor

    private fun inWindow(now: Double, stagedOnly: Boolean = false): Int {
        while (sent.isNotEmpty() && sent.first().time <= now - window) sent.removeFirst()
        return sent.sumOf { if (it.staged || !stagedOnly) it.bytes else 0 }
    }

    /** True if the frame rate of the stage allows the next update and there is room for one of the last size. */
    fun maySend(): Boolean {
        val now = clock()
        if (now - lastSend < 1.0 / STAGES[stage].fps - 0.005) return false
        val limit = rate * window
        val perSecond = rate * second
        val inSecond = sent.sumOf { if (it.time > now - second) it.bytes else 0 }
        if (inWindow(now) + minOf(lastSize * 1.25, limit) <= limit &&
            inSecond + minOf(lastSize * 1.25, perSecond) <= perSecond
        ) {
            return true
        }
        down(now)
        return false
    }

    private fun down(now: Double) {
        lowSince = null
        if (stage < STAGES.size - 1 && now - lastChange >= 1) {
            stage++
            lastChange = now
        }
    }

    /** [staged] false: a complete picture the client asked for, which does not count for the stage. */
    fun record(bytes: Int, staged: Boolean) {
        val now = clock()
        lastSize = bytes
        sent += Sent(now, bytes, staged)
        lastSend = now
        update()
    }

    fun update() {
        val now = clock()
        val current = inWindow(now, stagedOnly = true) / window
        val half = divisor > 1
        when {
            current > rate -> down(now)
            current < rate / (if (half) 8 else 2) -> {
                val since = lowSince
                if (since == null) {
                    lowSince = now
                } else if (stage > 0 && now - since >= (if (half) 10 else 5)) {
                    stage--
                    lastChange = now
                    lowSince = now
                }
            }
            else -> lowSince = null
        }
    }

    private companion object {
        val STAGES = listOf(Stage(5, 70, 1), Stage(3, 50, 1), Stage(2, 40, 1), Stage(1, 40, 2))
    }
}
