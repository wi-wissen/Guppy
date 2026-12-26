// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream

/** What a client of the large view does. */
internal interface RfbInput {
    /** [xt]: the XT keycode of a QEMU extended key event, or null. */
    fun key(down: Boolean, keysym: Int, xt: Int?)

    /** In pixels of the full picture; [mask]: buttons 1 to 3 as bits 0 to 2, the wheel as bits 3 to 6. */
    fun pointer(mask: Int, x: Int, y: Int)
}

/**
 * The server's side of one RFB connection: the handshake and the messages of the client. [run] reads until the
 * connection ends; a subclass sends the pictures.
 */
internal open class RfbServerSession(
    input: InputStream,
    private val output: OutputStream,
    private val name: String,
    private val listener: RfbInput?,
) {
    private val input = DataInputStream(BufferedInputStream(input, 16 * 1024))
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN") private val lock = Object()

    // Guarded by lock.
    protected var ready = false                  // ClientInit has come
    protected var initialised = false            // ServerInit has gone
    protected var encodings: Set<Int> = emptySet()
    protected var qualityLevel: Int? = null
    protected var shifts: IntArray? = null       // the client's own pixel format: red, green, blue, 1 = big endian
    protected var formatChanged = false
    protected var width = 0                      // the client's picture
    protected var height = 0
    protected var divisor = 1

    /** The pending request: null none, true only changes, false everything. */
    protected var request: Boolean? = null

    protected fun <T> guarded(block: () -> T): T = synchronized(lock, block)

    protected fun await(millis: Long) = synchronized(lock) { lock.wait(millis) }

    fun wake() = synchronized(lock) { lock.notifyAll() }

    protected fun write(data: ByteArray) {
        output.write(data)
        output.flush()
    }

    protected fun sendInit(width: Int, height: Int) {
        val title = name.toByteArray()
        write(Bytes().u16(width).u16(height).raw(Rfb.PIXEL_FORMAT).s32(title.size).raw(title).toByteArray())
    }

    /** Reads the client's messages until the connection ends. */
    fun run() {
        write(Rfb.VERSION)
        val minor = Rfb.version(input.readLimited(12, 12, "version"))
        if (minor >= 7) {
            write(byteArrayOf(1, 1))             // one security type: None
            if (input.readUnsignedByte() != 1) throw ProtocolException("security type refused")
            if (minor >= 8) write(ByteArray(4))
        } else {
            write(byteArrayOf(0, 0, 0, 1))
        }
        input.readUnsignedByte()                 // ClientInit
        synchronized(lock) { ready = true; lock.notifyAll() }
        while (true) {
            val kind = input.read()
            if (kind < 0) return
            message(kind)
        }
    }

    private fun message(kind: Int) {
        when (kind) {
            0 -> pixelFormat(input.readLimited(19, 19, "pixel format"))
            2 -> {
                input.readUnsignedByte()
                val count = input.readUnsignedShort()
                val known = LinkedHashSet<Int>()
                repeat(count) { input.readInt().let { if (known.size < 256) known += it } }
                synchronized(lock) {
                    encodings = known
                    qualityLevel = known.firstOrNull { it in Rfb.QUALITY_LEVELS }?.plus(32)
                }
            }
            3 -> {
                val incremental = input.readUnsignedByte() != 0
                input.readLong()
                synchronized(lock) {
                    if (request == null || !incremental) request = incremental
                    lock.notifyAll()
                }
            }
            4 -> {
                val down = input.readUnsignedByte() != 0
                input.readShort()
                val keysym = input.readInt()
                listener?.key(down, keysym, null)
            }
            5 -> {
                val mask = input.readUnsignedByte()
                val x = input.readUnsignedShort()
                val y = input.readUnsignedShort()
                val (atX, atY) = synchronized(lock) {
                    if (width == 0) return
                    minOf(x, width - 1) * divisor to minOf(y, height - 1) * divisor
                }
                listener?.pointer(mask, atX, atY)
            }
            6 -> {
                input.readLimited(3, 3, "padding")
                val length = input.readInt()     // no clipboard: dropped
                if (length !in 0..Rfb.MAX_CUT_TEXT) throw ProtocolException("clipboard text too long")
                input.readLimited(length, Rfb.MAX_CUT_TEXT, "clipboard text")
            }
            255 -> {
                if (input.readUnsignedByte() != 0) throw ProtocolException("unsupported QEMU message")
                val down = input.readUnsignedShort() != 0
                val keysym = input.readInt()
                val keycode = input.readInt()
                listener?.key(down, keysym, keycode)
            }
            else -> throw ProtocolException("unsupported message $kind")
        }
    }

    private fun pixelFormat(data: ByteArray) {
        val format = data.copyOfRange(3, 19)
        val fits = format[0].toInt() == 32 && format[3].toInt() != 0 &&
            (4..9).all { format[it] == Rfb.PIXEL_FORMAT[it] } && (10..12).all { format[it] in 0..24 }
        if (!fits) throw ProtocolException("unsupported pixel format (32 bits true colour only)")
        val own = format[2].toInt() == 0 && (10..12).all { format[it] == Rfb.PIXEL_FORMAT[it] }
        synchronized(lock) {
            shifts = if (own) null else intArrayOf(
                format[10].toInt(), format[11].toInt(), format[12].toInt(), if (format[2].toInt() != 0) 1 else 0,
            )
            formatChanged = true
        }
    }
}

/**
 * One large view of this device. [run] reads on one thread, [pump] sends on another: only tiles that changed,
 * at most 5 pictures a second, within the [Budget]; a next picture only when the last one is on its way.
 */
internal class RfbView(
    input: InputStream,
    output: OutputStream,
    name: String,
    jpeg: JpegCodec,
    listener: RfbInput,
    private val budget: Budget = Budget(),
) : RfbServerSession(input, output, name, listener) {
    private val encoder = TightEncoder(jpeg, independent = false)
    private var frame: Frame? = null             // guarded
    private var ended = false                    // guarded
    private var sent: Frame? = null              // what the client has, at its size
    private var sentFrom: Frame? = null          // the full picture that was made from
    private var keyAnnounced = false

    fun offer(frame: Frame) {
        guarded { this.frame = frame }
        wake()
    }

    fun end() {
        guarded { ended = true }
        wake()
    }

    /** Sends until [end] or an error of the connection. */
    fun pump() {
        try {
            while (true) {
                val more = step() ?: return
                if (!more) await(PUMP_MS)
            }
        } finally {
            encoder.close()
        }
    }

    private class Work(val frame: Frame, val full: Boolean, val desktopSize: Boolean, val tight: Boolean, val qemu: Boolean, val level: Int?, val shifts: IntArray?)

    /** One look; true if something was sent, null at the end. */
    private fun step(): Boolean? {
        var init = false
        val work = guarded {
            if (ended) return@guarded null
            val current = frame
            if (current == null || !ready) return@guarded Unit
            if (!initialised) {
                width = current.width
                height = current.height
                initialised = true
                init = true
                return@guarded current
            }
            val pending = request ?: return@guarded Unit
            if (formatChanged) { formatChanged = false; sent = null }
            Work(
                current, !pending, Rfb.DESKTOP_SIZE in encodings, Rfb.TIGHT in encodings, Rfb.QEMU_KEY in encodings,
                qualityLevel, shifts,
            )
        } ?: return null
        if (init) {
            work as Frame
            sendInit(work.width, work.height)
            return true
        }
        return if (work is Work) picture(work) else false
    }

    private fun picture(work: Work): Boolean {
        budget.update()
        if (!work.full && (work.frame === sentFrom || !budget.maySend())) return false
        // A complete picture the client asked for keeps to the budget too, after the first.
        if (work.full && sentFrom != null && !budget.maySend()) return false
        val divisor = if (work.desktopSize) budget.divisor else 1
        val picture = if (divisor == 1) work.frame else downscale(work.frame)
        val resized = guarded { picture.width != width || picture.height != height }
        if (resized) {
            if (!work.desktopSize) throw ProtocolException("the screen size changed and the client cannot follow")
            guarded { width = picture.width; height = picture.height; this.divisor = divisor; request = null }
            sent = null
            sentFrom = null
            send(Bytes().u8(0).u8(0).u16(1).rectangle(0, 0, picture.width, picture.height, Rfb.DESKTOP_SIZE).toByteArray(), false)
            return true
        }
        val extra = ArrayList<ByteArray>()
        if (work.qemu && !keyAnnounced) {
            keyAnnounced = true
            extra += Bytes().rectangle(0, 0, 0, 0, Rfb.QEMU_KEY).toByteArray()
        }
        val tiles = changedTiles(picture, if (work.full) null else sent)
        sentFrom = work.frame
        if (tiles.isEmpty() && extra.isEmpty() && !work.full) return false
        val data = if (work.tight) {
            encoder.update(picture, tiles, work.level?.let { minOf(budget.quality, 10 + 10 * it) }, extra)
        } else {
            raw(picture, tiles, extra, work.shifts)
        }
        sent = picture
        guarded { request = null }
        send(data, !work.full)
        return true
    }

    private fun send(data: ByteArray, staged: Boolean) {
        write(data)
        budget.record(data.size, staged)
    }

    private fun raw(frame: Frame, tiles: List<Tile>, before: List<ByteArray>, shifts: IntArray?): ByteArray {
        val rects = mergeTiles(tiles.associateWith { false }, Int.MAX_VALUE)
        val out = Bytes()
        out.u8(0).u8(0).u16(before.size + rects.size)
        before.forEach(out::raw)
        for (rect in rects) {
            val x = rect.column0 * Rfb.TILE
            val y = rect.row0 * Rfb.TILE
            val x1 = minOf(frame.width, rect.column1 * Rfb.TILE)
            val y1 = minOf(frame.height, rect.row1 * Rfb.TILE)
            out.rectangle(x, y, x1 - x, y1 - y, Rfb.RAW)
            for (row in y until y1) for (at in row * frame.width + x until row * frame.width + x1) {
                val pixel = frame.pixels[at] and Rfb.RGB
                val value = if (shifts == null) pixel else {
                    (pixel ushr 16 shl shifts[0]) or (pixel ushr 8 and 0xff shl shifts[1]) or (pixel and 0xff shl shifts[2])
                }
                out.s32(if (shifts != null && shifts[3] == 1) value else Integer.reverseBytes(value))
            }
        }
        return out.toByteArray()
    }

    private companion object {
        const val PUMP_MS = 100L
    }
}
