// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import java.io.InputStream
import java.io.OutputStream

/**
 * The teacher's screen for all devices, as goldfish_classroom_show.py: every update is encoded once and the
 * same bytes go to every device that needs the same tiles. A device that is behind keeps the set of tiles it
 * still needs and gets them from the newest picture when it can take them. At most 4 updates a second, and
 * after an update of N bytes the next one waits N / 250 000 seconds, so that no device gets more than
 * 2 Mbit/s on average.
 */
internal class Broadcast(
    jpeg: JpegCodec,
    private val name: String,
    private val clock: () -> Double = { System.nanoTime() / 1e9 },
) : AutoCloseable {
    private val encoder = TightEncoder(jpeg, independent = true)
    private val receivers = LinkedHashSet<Receiver>()
    private var frame: Frame? = null
    private var compared: Frame? = null
    private var nextTime = 0.0
    private var closed = false

    /** For the tests: how often something was encoded, and how many bytes. */
    var updates = 0
        private set
    var bytesEncoded = 0L
        private set

    val count: Int get() = synchronized(this) { receivers.size }

    /** One device. [run] serves it until its connection ends. */
    inner class Receiver(input: InputStream, output: OutputStream) : RfbServerSession(input, output, name, null) {
        /** null: everything. */
        internal var dirty: HashSet<Tile>? = null
        private var pending: ByteArray? = null
        private var ended = false

        /** Since when the connection has not taken what was written. */
        private var busySince: Double? = null

        fun serve() {
            synchronized(this@Broadcast) { if (closed) return else receivers += this }
            val writer = Thread(::write, "classroom-show").apply { isDaemon = true; start() }
            try {
                run()
            } finally {
                synchronized(this@Broadcast) { receivers -= this }
                guarded { ended = true }
                wake()
                writer.interrupt()
            }
        }

        private fun write() {
            try {
                while (true) {
                    var data: ByteArray? = null
                    val end = guarded { data = pending; ended }
                    if (end) return
                    val now = data
                    if (now == null) {
                        await(500)
                    } else {
                        write(now)
                        guarded { pending = null; busySince = null }
                    }
                }
            } catch (_: java.io.IOException) {
                // run() notices the end of the connection, too.
            } catch (_: InterruptedException) {
            }
        }

        /** Hands the connection the next message; only when it has taken the last one. */
        internal fun hand(data: ByteArray) {
            guarded { pending = data; busySince = clock(); request = null }
            wake()
        }

        internal fun init(width: Int, height: Int) {
            val start = guarded {
                if (!ready || initialised || pending != null) return@guarded false
                initialised = true
                this.width = width
                this.height = height
                true
            }
            if (start) {
                val title = name.toByteArray()
                guarded { pending = Bytes().u16(width).u16(height).raw(Rfb.PIXEL_FORMAT).s32(title.size).raw(title).toByteArray(); busySince = clock() }
                wake()
            }
        }

        internal fun wants(): Boolean = guarded {
            if (!initialised || request == null || pending != null) return@guarded false
            if (request == false) dirty = null
            Rfb.TIGHT in encodings && Rfb.DESKTOP_SIZE in encodings
        }

        /** True once after a change of the size. */
        internal fun follow(width: Int, height: Int): Boolean = guarded {
            (this.width != width || this.height != height).also { this.width = width; this.height = height }
        }

        internal val stalled: Boolean get() = guarded { busySince?.let { clock() - it > STALLED_SECONDS } ?: false }
    }

    @Synchronized
    fun offer(frame: Frame) {
        this.frame = frame
    }

    /** On a timer, about every 50 ms. Returns the receivers that have taken nothing for too long. */
    @Synchronized
    fun pump(): List<Receiver> {
        val frame = frame
        if (frame == null || closed) return emptyList()
        for (receiver in receivers) receiver.init(frame.width, frame.height)
        val stalled = receivers.filter { it.stalled }
        val now = clock()
        if (now < nextTime) return stalled
        if (frame !== compared) {
            val previous = compared
            val sameSize = previous != null && previous.width == frame.width && previous.height == frame.height
            val changed = if (receivers.any { it.dirty != null }) changedTiles(frame, previous) else emptyList()
            compared = frame
            for (receiver in receivers) if (sameSize) receiver.dirty?.addAll(changed) else receiver.dirty = null
        }
        val groups = LinkedHashMap<Set<Tile>, MutableList<Receiver>>()
        val everything = ArrayList<Receiver>()
        for (receiver in receivers) {
            if (!receiver.wants()) continue
            val dirty = receiver.dirty
            when {
                receiver.follow(frame.width, frame.height) -> {
                    // An update of its own (rfbproto, DesktopSize); then everything.
                    receiver.dirty = null
                    receiver.hand(Bytes().u8(0).u8(0).u16(1).rectangle(0, 0, frame.width, frame.height, Rfb.DESKTOP_SIZE).toByteArray())
                }
                dirty == null -> everything += receiver
                dirty.isNotEmpty() -> groups.getOrPut(dirty) { ArrayList() } += receiver
            }
        }
        var largest = 0
        fun send(tiles: Collection<Tile>, to: List<Receiver>) {
            val data = encoder.update(frame, tiles, JPEG_QUALITY)
            updates++
            bytesEncoded += data.size
            largest = maxOf(largest, data.size)
            for (receiver in to) {
                receiver.dirty = HashSet()
                receiver.hand(data)
            }
        }
        if (everything.isNotEmpty()) send(changedTiles(frame, null), everything)
        for ((tiles, to) in groups.entries.toList()) send(tiles.toList(), to)
        if (largest > 0) nextTime = now + maxOf(1.0 / UPDATES_PER_SECOND, largest / BYTES_PER_SECOND)
        return stalled
    }

    @Synchronized
    override fun close() {
        closed = true
        encoder.close()
    }

    companion object {
        const val UPDATES_PER_SECOND = 4
        const val BYTES_PER_SECOND = 250_000.0
        const val JPEG_QUALITY = 80
        const val STALLED_SECONDS = 20
    }
}
