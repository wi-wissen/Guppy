// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** RFB against goldfish_rfb.py and goldfish_classroom_show.py, both directions. */
class RfbInteropTest {
    @get:Rule
    val limit: Timeout = Timeout.seconds(40)

    private val scenes = listOf(
        Pictures.screen(1280, 800, 1), Pictures.screen(1280, 800, 2), Pictures.screen(1280, 800, 2, photo = false),
        Pictures.screen(1277, 803, 3), Pictures.screen(100, 60, 4), Pictures.screen(1280, 800, 5),
    )

    private fun fromGoldfish(kind: String, jpeg: Boolean): File {
        Goldfish.need()
        val folder = Goldfish.folder()
        scenes.forEachIndexed { number, scene -> Pictures.write(File(folder, "$number.raw"), scene) }
        val peer = Goldfish.script("rfb_peer.py", kind, folder.path, *(if (jpeg) arrayOf("jpeg") else emptyArray())).start()
        val frames = LinkedBlockingQueue<Frame>()
        val client = RfbClient(peer.inputStream, peer.outputStream, Pictures, frames::add)
        val reader = thread { try { client.run() } catch (error: java.io.IOException) { if (peer.isAlive) error.printStackTrace() } }
        try {
            // Every size change brings a complete picture; within one size every scene arrives.
            for ((number, scene) in scenes.withIndex()) {
                var last: Frame? = null
                while (true) {
                    val frame = frames.poll(10, TimeUnit.SECONDS) ?: break
                    last = frame
                    if (frame.width == scene.width && (if (jpeg) Pictures.difference(frame, scene) < 3 else Pictures.same(frame, scene))) break
                }
                assertTrue("scene $number", last != null)
                assertEquals("scene $number", scene.width to scene.height, last!!.width to last.height)
                assertTrue("scene $number differs", if (jpeg) Pictures.difference(last, scene) < 3 else Pictures.same(last, scene))
            }
            if (kind == "server") {
                client.pointer(1, 10, 20)
                client.key(true, 'a'.code)
                client.pointer(0, 5000, 5000)
            }
        } finally {
            peer.outputStream.close()
            peer.waitFor(5, TimeUnit.SECONDS)
            peer.destroy()
            reader.join(2000)
        }
        return folder
    }

    @Test
    fun `our client shows a Goldfish device without loss`() {
        val events = File(fromGoldfish("server", jpeg = false), "events.json").readText()
        assertEquals("""[["pointer", 1, 10, 20], ["key", true, 97, null], ["pointer", 0, 1279, 799]]""", events)
    }

    @Test
    fun `our client shows a Goldfish device with photos`() { fromGoldfish("server", jpeg = true) }

    @Test
    fun `our client shows the screen of a teacher PC`() { fromGoldfish("show", jpeg = true) }

    @Test
    fun `our client shows the screen of a teacher PC without loss`() { fromGoldfish("show", jpeg = false) }

    /** Goldfish's client against one of our servers; [offer] and [pump] drive it. */
    private fun toGoldfish(lossy: Boolean, start: (java.io.InputStream, java.io.OutputStream, RfbInput) -> Pair<(Frame) -> Unit, () -> Unit>) {
        Goldfish.need()
        val folder = Goldfish.folder()
        File(folder, "input.json").writeText("""[["key", true, 97, 30], ["key", false, 97, 30], ["pointer", 1, 100, 50], ["pointer", 0, 100, 50]]""")
        val pictures = if (lossy) scenes else scenes.map { Frame(IntArray(it.pixels.size) { at -> it.pixels[at] and 0xe0e0c0 }, it.width, it.height) }
        val peer = Goldfish.script("rfb_peer.py", "client", folder.path, "100").start()
        val events = LinkedBlockingQueue<String>()
        val input = object : RfbInput {
            override fun key(down: Boolean, keysym: Int, xt: Int?) { events += "key $down $keysym $xt" }
            override fun pointer(mask: Int, x: Int, y: Int) { events += "pointer $mask $x $y" }
        }
        val (offer, stop) = start(peer.inputStream, peer.outputStream, input)
        try {
            var seen = 0
            for ((number, scene) in pictures.withIndex()) {
                offer(scene)
                val end = System.nanoTime() + 8_000_000_000
                while (true) {
                    val file = File(folder, "$seen.raw")
                    if (file.exists()) {
                        seen++
                        val picture = Pictures.read(file)
                        val close = Pictures.difference(picture, scene)
                        if (if (lossy) close < 3 else close == 0.0) break
                    }
                    assertTrue("scene $number did not arrive", System.nanoTime() < end)
                    Thread.sleep(5)
                }
            }
            if (events.isNotEmpty()) {
                assertEquals(listOf("key true 97 30", "key false 97 30", "pointer 1 100 50", "pointer 0 100 50"), events.toList())
            }
        } finally {
            stop()
            peer.destroy()
        }
    }

    private fun view(lossy: Boolean) = toGoldfish(lossy) { input, output, listener ->
        val view = RfbView(input, output, "r204-07", Pictures, listener, Budget(rate = 1e9))
        thread { try { view.run() } catch (_: java.io.IOException) { } finally { view.end() } }
        thread { try { view.pump() } catch (_: java.io.IOException) { } }
        Pair(view::offer, view::end)
    }

    @Test
    fun `Goldfish's app shows our device with photos`() = view(true)

    @Test
    fun `Goldfish's app shows our device without loss`() = view(false)

    @Test
    fun `Goldfish's viewer shows our teacher's screen`() = toGoldfish(true) { input, output, _ ->
        val broadcast = Broadcast(Pictures, "r204-lehrer")
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        thread { try { broadcast.Receiver(input, output).serve() } catch (_: java.io.IOException) { } }
        thread { while (running.get()) { broadcast.pump(); Thread.sleep(20) }; broadcast.close() }
        Pair(broadcast::offer) { running.set(false) }
    }
}
