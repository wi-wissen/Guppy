// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException

/** The large view of one device. It connects again by itself until it is closed. */
public class RemoteView internal constructor(
    public val name: String,
    public val mode: ViewMode,
    private val jpeg: JpegCodec,
    /** Connects, or throws; null while the device is not there. */
    private val connect: () -> Outgoing?,
    private val onClose: (RemoteView) -> Unit,
) : AutoCloseable {
    public enum class Status { CONNECTING, OPEN, CLOSED }
    public enum class Button(internal val bit: Int) { LEFT(1), MIDDLE(2), RIGHT(4) }

    private val mutableFrame = MutableStateFlow<Frame?>(null)
    private val mutableStatus = MutableStateFlow(Status.CONNECTING)

    /** The screen of the device; null until the first complete picture. */
    public val frame: StateFlow<Frame?> = mutableFrame.asStateFlow()
    public val status: StateFlow<Status> = mutableStatus.asStateFlow()

    @Volatile private var connection: Outgoing? = null
    @Volatile private var client: RfbClient? = null
    @Volatile private var closed = false

    // Guarded by input.
    private val input = Any()
    private val keys = LinkedHashSet<Int>()
    private var mask = 0
    private var last = 0 to 0

    private val thread = Thread(::run, "classroom-remote-view").apply { isDaemon = true }

    internal fun start() = thread.start()

    private fun run() {
        while (!closed) {
            try {
                val opened = connect()
                if (opened != null) {
                    connection = opened
                    if (closed) return opened.close()
                    RfbClient(opened.input, opened.output, jpeg) { picture ->
                        mutableFrame.value = picture
                        become(Status.OPEN)
                    }.also { client = it }.run()
                }
            } catch (_: IOException) {
                // Again, below.
            }
            client = null
            connection?.close()
            synchronized(input) { keys.clear(); mask = 0 }
            if (closed) return
            become(Status.CONNECTING)
            try { Thread.sleep(RETRY_MILLIS) } catch (_: InterruptedException) { }
        }
    }

    /** Closed is the end: whoever closes it in this moment has the last word. */
    private fun become(status: Status) = mutableStatus.update { if (it == Status.CLOSED) it else status }

    private inline fun send(block: (RfbClient) -> Unit) {
        val client = client ?: return
        if (mode != ViewMode.CONTROL || closed) return
        synchronized(input) { try { block(client) } catch (_: IOException) { connection?.close() } }
    }

    /** The pointer in pixels of [frame], with the buttons that are held. Not on the main thread: it sends. */
    public fun pointer(x: Int, y: Int, buttons: Set<Button> = emptySet()): Unit = send {
        mask = buttons.sumOf(Button::bit)
        last = x to y
        it.pointer(mask, x, y)
    }

    /** Steps of the wheel, down and right positive. */
    public fun scroll(x: Int, y: Int, dx: Int, dy: Int): Unit = send {
        for ((steps, less, more) in listOf(Triple(dy, 8, 16), Triple(dx, 32, 64))) {
            repeat(minOf(10, kotlin.math.abs(steps))) { _ ->
                it.pointer(mask or (if (steps > 0) more else less), x, y)
                it.pointer(mask, x, y)
            }
        }
    }

    /** Types [text], also characters the device's keyboard does not have. */
    public fun text(text: String): Unit = send { client ->
        text.codePoints().limit(MAX_TEXT).forEach { codePoint ->
            val keysym = if (codePoint == '\n'.code) 0xff0d else Keysyms.of(codePoint)
            if (codePoint >= 0x20 || codePoint == '\n'.code) { client.key(true, keysym); client.key(false, keysym) }
        }
    }

    /** An X11 keysym, for example 0xff1b for Esc. */
    public fun key(keysym: Int, down: Boolean): Unit = send {
        if (down) keys += keysym else keys -= keysym
        it.key(down, keysym)
    }

    /** Lets go of every key and button, for example when the view loses the focus. */
    public fun releaseAll(): Unit = send { client ->
        keys.forEach { client.key(false, it) }
        keys.clear()
        if (mask != 0) client.pointer(0, last.first, last.second)
        mask = 0
    }

    override fun close() {
        if (closed) return
        releaseAll()
        closed = true
        mutableStatus.value = Status.CLOSED
        connection?.close()
        thread.interrupt()
        onClose(this)
    }

    private companion object {
        const val RETRY_MILLIS = 3000L
        const val MAX_TEXT = 1000L
    }
}
