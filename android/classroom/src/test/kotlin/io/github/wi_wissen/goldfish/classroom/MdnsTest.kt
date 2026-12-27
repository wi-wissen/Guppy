// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Announcing and finding, on the loopback interface where nothing else answers. Avahi: [AvahiTest]. */
class MdnsTest {
    private val open = ArrayList<AutoCloseable>()
    private val events = LinkedBlockingQueue<Pair<String, Announced?>>()

    @After
    fun closeAll() = open.asReversed().forEach(AutoCloseable::close)

    private fun announcer(name: String, boot: String = "1") =
        Announcer(name, name.substringBefore('-'), name.substringAfter('-'), boot, 47100, loopback = true).also { open += it; it.start() }

    private fun finder() = Finder({ events += it.name to it }, { events += it to null }, loopback = true).also { open += it; it.start() }

    private fun next(name: String): Announced? {
        val end = System.nanoTime() + 6_000_000_000
        while (true) {
            val event = events.poll(end - System.nanoTime(), TimeUnit.NANOSECONDS) ?: throw AssertionError("nothing about $name")
            if (event.first == name) return event.second
        }
    }

    @Test
    fun `devices are found, leave and come back`() {
        val first = announcer("m1-01")
        finder()
        val device = next("m1-01")!!
        assertEquals(listOf("m1", "01", "1", 47100), listOf(device.room, device.seat, device.boot, device.port))
        assertEquals("m1-02", next("m1-02".also { announcer(it) })!!.name)      // after the finder
        first.close()
        assertNull(next("m1-01"))
        announcer("m1-01", boot = "2")
        assertEquals("2", next("m1-01")!!.boot)
    }

    /** Whether Android survives the closing shows only `finding.py`: the threads here must neither end early nor pile up. */
    @Test
    fun `many changes of the network leave one listener, and closing none`() {
        fun threads(name: String) = Thread.getAllStackTraces().keys.count { it.name == name && it.isAlive }
        fun settled(name: String, count: Int): Boolean {
            repeat(100) { if (threads(name) == count) return true else Thread.sleep(50) }
            return false
        }
        assertTrue("others of this process", settled("classroom-mdns-in", 0) && settled("classroom-announcer", 0))
        val device = announcer("m4-01")
        repeat(300) {
            device.networkChanged()
            Thread.sleep(2)
        }
        Thread.sleep(400)
        assertTrue("${threads("classroom-mdns-in")} listeners", settled("classroom-mdns-in", 1))
        finder()
        assertNotNull(next("m4-01"))
        device.close()
        assertNull("the goodbye is sent before", next("m4-01"))
        assertTrue(settled("classroom-announcer", 0) && settled("classroom-mdns-in", 1)) // that of the finder
        device.close()
    }

    @Test
    fun `a device is resolved again on demand`() {
        announcer("m2-01")
        val finder = finder()
        assertNotNull(next("m2-01"))
        finder.resolve("m2-01")
        assertNotNull(next("m2-01"))
    }

    @Test
    fun `the check of the network hears itself, and says what is wrong`() {
        assertNull(NetworkCheck.run(3_000, true, Mdns.PORT))
        assertEquals("nothing heard", NetworkCheck.run(500, true, 5354))
        // As if the system had not what is needed: an error, not an exception of the network.
        assertTrue(NetworkCheck.run(500, true, 70_000)!!.contains("IllegalArgumentException"))
    }

    @Test
    fun `messages survive writing and reading`() {
        val name = listOf("r204-07") + Mdns.SERVICE
        val message = DnsMessage(
            7, true, listOf(DnsMessage.Question(name, DnsMessage.ANY, true)),
            listOf(
                DnsMessage.Record(Mdns.SERVICE, DnsMessage.PTR, DnsMessage.Pointer(name), 4500),
                DnsMessage.Record(name, DnsMessage.SRV, DnsMessage.Service(47100, listOf("r204-07", "local")), 120, true),
                DnsMessage.Record(name, DnsMessage.TXT, DnsMessage.Text(mapOf("room" to "r204")), 4500, true),
            ),
        )
        val data = message.encode()
        val read = DnsMessage.decode(data, data.size)!!
        assertEquals(message.answers.map { it.data }, read.answers.map { it.data })
        assertEquals(message.answers.map { it.name }, read.answers.map { it.name })
        // Names are written once: "_goldfish-classroom" is there a single time.
        assertEquals(2, String(data, Charsets.ISO_8859_1).split("_goldfish-classroom").size)
        assertEquals(listOf(true, true, 7), listOf(read.questions[0].unicast, read.answers[1].flush, read.id))
        // Damaged in every way: null or a message, never an exception or a hang.
        val random = Random(1)
        repeat(20_000) {
            val broken = data.copyOf(random.nextInt(data.size + 1))
            repeat(random.nextInt(4)) { if (broken.isNotEmpty()) broken[random.nextInt(broken.size)] = random.nextInt().toByte() }
            DnsMessage.decode(broken, broken.size)
        }
        // A name that points to itself.
        val loop = ByteArray(12) + byteArrayOf(0xc0.toByte(), 12, 0, 12, 0, 1)
        loop[5] = 1
        assertNull(DnsMessage.decode(loop, loop.size))
    }
}
