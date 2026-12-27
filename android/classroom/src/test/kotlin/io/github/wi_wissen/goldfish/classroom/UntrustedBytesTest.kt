// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random

/** Everything that reads from the network, fed with damaged and hostile bytes: IOException or a result, nothing else. */
class UntrustedBytesTest {
    @get:Rule
    val limit: Timeout = Timeout.seconds(40)

    private fun read(data: ByteArray, keep: Int = 1000) = MessageReader(ByteArrayInputStream(data), keep).let { reader -> generateSequence { reader.next() }.toList() }

    @Test
    fun messages() {
        val many = Message(mapOf("a" to "ä\"\\\u0001"), ByteArray(40_000) { it.toByte() }).encode() + Message(mapOf("b" to listOf(1, 2.5, null, true))).encode()
        val back = read(many, 100_000)
        assertEquals("ä\"\\\u0001", back[0].header["a"])
        assertArrayEquals(ByteArray(40_000) { it.toByte() }, back[0].payload)
        assertEquals(listOf(1L, 2.5, null, true), back[1].header["b"])
        assertNull(read(many)[0].payload)                    // too much to keep: dropped, and what follows is read
        for (bad in listOf("x\n", "\n", "[]\n", "{\"size\":8388609}\n", "{\"size\":1.5}\n", "{\"size\":\"1\"}\n", "{\"a\":1,}\n", "{\"a\":\"\\ud8\"}\n", "{'a':1}\n", "{\"a\":01}\n", "{\"a\":NaN}\n", "{\"size\":5}\nab", "{\"a\":" + "[".repeat(40) + "\n")) {
            assertThrows(bad, IOException::class.java) { read(bad.toByteArray()) }
        }
        assertThrows(IOException::class.java) { read(ByteArray(MAX_HEADER + 2) { 'x'.code.toByte() }) }
        val random = Random(2)
        repeat(5000) {
            val broken = many.copyOf(random.nextInt(300))
            repeat(3) { if (broken.isNotEmpty()) broken[random.nextInt(broken.size)] = random.nextInt().toByte() }
            try { read(broken) } catch (_: IOException) { }
        }
    }

    private fun client(data: ByteArray): Pair<RfbClient, List<Frame>> {
        val frames = ArrayList<Frame>()
        return RfbClient(ByteArrayInputStream(data), ByteArrayOutputStream(), Pictures, frames::add) to frames
    }

    private fun hello(width: Int, height: Int) = Bytes().raw(Rfb.VERSION).u8(1).u8(1).s32(0).u16(width).u16(height).raw(Rfb.PIXEL_FORMAT).s32(1).u8('x'.code)

    @Test
    fun `a server of the large view`() {
        val screen = Pictures.screen(200, 130, 1)
        val update = TightEncoder(Pictures, false).use { it.update(screen, changedTiles(screen, null), 80) }
        val good = hello(200, 130).raw(update).toByteArray()
        client(good).let { (client, frames) -> client.run(); assertTrue(Pictures.difference(frames.single(), screen) < 3) }
        fun refused(what: String, data: Bytes) = assertThrows(what, IOException::class.java) { client(data.toByteArray()).first.run() }
        refused("huge", hello(60_000, 60_000))
        refused("too many pixels", hello(8000, 8000))
        refused("empty", hello(0, 10))
        refused("name", Bytes().raw(Rfb.VERSION).u8(1).u8(1).s32(0).u16(9).u16(9).raw(Rfb.PIXEL_FORMAT).s32(-1))
        refused("password", Bytes().raw(Rfb.VERSION).u8(1).u8(2))
        fun rect(x: Int, y: Int, w: Int, h: Int, encoding: Int) = hello(200, 130).u8(0).u8(0).u16(1).rectangle(x, y, w, h, encoding)
        refused("outside", rect(150, 0, 51, 1, Rfb.TIGHT).u8(0x80).rgb(0))
        refused("encoding", rect(0, 0, 1, 1, 5))
        refused("a JPEG of another size", rect(0, 0, 64, 64, Rfb.TIGHT).u8(0x90).let { out -> Pictures.encode(IntArray(100), 10, 10, 80).let { out.compact(it.size).raw(it) } })
        refused("a zlib bomb", rect(0, 0, 64, 64, Rfb.TIGHT).u8(0x00).let { out ->
            val packed = ByteArrayOutputStream().also { java.util.zip.DeflaterOutputStream(it).use { zip -> zip.write(ByteArray(3_000_000)) } }.toByteArray()
            out.compact(packed.size).raw(packed)
        })
        refused("painting again and again", hello(200, 130).u8(0).u8(0).u16(65_535).also { out -> repeat(65_535) { out.rectangle(0, 0, 200, 130, Rfb.TIGHT).u8(0x80).rgb(it) } })
        val random = Random(3)
        repeat(3000) {
            val broken = good.copyOf(random.nextInt(good.size + 1))
            repeat(1 + random.nextInt(4)) { if (broken.size > 60) broken[random.nextInt(12, broken.size)] = random.nextInt().toByte() }
            try { client(broken).first.run() } catch (_: IOException) { }
        }
    }

    @Test
    fun `a client of the large view`() {
        val good = Bytes().raw(Rfb.VERSION).u8(1).u8(1).u8(2).u8(0).u16(2).s32(7).s32(-24).u8(3).u8(0).u16(0).u16(0).u16(9).u16(9)
            .u8(5).u8(1).u16(3).u16(4).u8(4).u8(1).u16(0).s32(97).u8(6).u8(0).u16(0).s32(3).u8(1).u8(2).u8(3).toByteArray()
        fun serve(data: ByteArray) = RfbServerSession(ByteArrayInputStream(data), ByteArrayOutputStream(), "x", null).run()
        serve(good)
        assertThrows(IOException::class.java) { serve(good.copyOf(14) + byteArrayOf(6, 0, 0, 0, 0x7f, 0, 0, 0)) }
        assertThrows(IOException::class.java) { serve(good.copyOf(14) + byteArrayOf(99)) }
        val random = Random(4)
        repeat(20_000) {
            val broken = good.copyOf(random.nextInt(good.size + 1))
            repeat(random.nextInt(4)) { if (broken.isNotEmpty()) broken[random.nextInt(broken.size)] = random.nextInt().toByte() }
            try { serve(broken) } catch (_: IOException) { }
        }
    }

    @Test
    fun `picture headers`() {
        val jpeg = Pictures.encode(IntArray(70 * 30), 70, 30, 60)
        assertEquals(70 to 30, ImageHeader.read(jpeg)!!.let { it.width to it.height })
        val webp = java.util.Base64.getDecoder().decode("UklGRiQAAABXRUJQVlA4IBgAAAAwAQCdASoBAAEAAgA0JaQAA3AA/vuUAAA=")
        assertEquals(1 to 1, ImageHeader.read(webp)!!.let { it.width to it.height })
        val random = Random(5)
        repeat(20_000) {
            val broken = (if (it % 2 == 0) jpeg else webp).let { data -> data.copyOf(random.nextInt(data.size + 1)) }
            repeat(3) { if (broken.size > 4) broken[random.nextInt(4, broken.size)] = random.nextInt().toByte() }
            ImageHeader.read(broken)
        }
    }

    @Test
    fun `the budget holds 1 Mbit a second and recovers`() {
        var now = 0.0
        val budget = Budget(clock = { now })
        var sent = 0
        var pictures = 0
        while (now < 30) {
            if (budget.maySend()) { val size = 60_000 / budget.divisor / budget.divisor; budget.record(size, true); sent += size; pictures++ }
            now += 0.05
        }
        assertTrue("$sent bytes", sent <= 30 * 125_000 * 1.05)
        assertTrue(budget.quality < 70)
        while (now < 90) { budget.update(); now += 0.1 }
        assertEquals(70 to 1, budget.quality to budget.divisor)
        assertTrue(pictures > 20)
    }

    @Test
    fun `the teacher's screen is encoded once for many`() {
        val broadcast = Broadcast(Pictures, "x")
        val screen = Pictures.screen(640, 400, 1)
        val ask = Bytes().raw(Rfb.VERSION).u8(1).u8(1).u8(2).u8(0).u16(3).s32(7).s32(-223).s32(-24).u8(3).u8(0).u16(0).u16(0).u16(640).u16(400).toByteArray()
        val outputs = List(30) { ByteArrayOutputStream() }
        val inputs = outputs.map { java.io.PipedInputStream(1000) }
        val ends = inputs.map { java.io.PipedOutputStream(it) }
        val threads = outputs.mapIndexed { index, output -> kotlin.concurrent.thread { broadcast.Receiver(inputs[index], output).serve() } }
        eventually("all are there") { broadcast.takeIf { it.count == 30 } }
        ends.forEach { it.write(ask); it.flush() }
        broadcast.offer(screen)
        eventually("one update for all") {
            broadcast.pump()
            broadcast.takeIf { outputs.all { it.size() > 1000 } }
        }
        Thread.sleep(100)
        assertTrue("${broadcast.updates} updates", broadcast.updates in 1..3)
        assertEquals(1, outputs.map { it.size() }.distinct().size)
        ends.forEach { it.close() }
        threads.forEach { it.join(2000) }
        assertEquals(0, broadcast.count)
        broadcast.close()
    }
}
