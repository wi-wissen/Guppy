// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Announcing and finding against Avahi, which Goldfish OS uses. Needs a running avahi-daemon. */
class AvahiTest {
    @Before
    fun avahi() {
        val runs = Goldfish.has("avahi-browse") &&
            ProcessBuilder("avahi-browse", "-apt").redirectErrorStream(true).start().run { inputStream.readBytes(); waitFor() == 0 }
        Goldfish.need(runs, "a running avahi-daemon and avahi-utils")
    }

    private fun browse(): List<String> =
        ProcessBuilder("avahi-browse", "-rpt", "_goldfish-classroom._tcp").start().inputStream.bufferedReader().readLines()
            .filter { it.startsWith("=") }

    @Test
    fun `Avahi finds a tablet and notices when it leaves`() {
        val announcer = Announcer("av1-07", "av1", "07", "42", 47100, loopback = true)
        announcer.start()
        Thread.sleep(1200)
        val line = browse().firstOrNull { ";av1-07;" in it }
        assertNotNull("Avahi does not see the tablet", line)
        assertTrue(line, ";av1-07.local;127.0.0.1;47100;" in line!!)
        for (entry in listOf("room=av1", "seat=07", "boot=42", "v=1")) assertTrue(line, "\"$entry\"" in line)
        announcer.close()
        Thread.sleep(1500)
        assertNull(browse().firstOrNull { ";av1-07;" in it })
    }

    @Test
    fun `a tablet finds a Goldfish device, its new start and its end`() {
        val events = LinkedBlockingQueue<Pair<String, Announced?>>()
        fun publish(boot: String) = ProcessBuilder(
            "avahi-publish", "-s", "av2-03", "_goldfish-classroom._tcp", "47100", "room=av2", "seat=03", "boot=$boot", "v=1",
        ).start()
        fun next(): Announced? {
            while (true) {
                val event = events.poll(8, TimeUnit.SECONDS) ?: throw AssertionError("nothing found")
                if (event.first == "av2-03") return event.second
            }
        }
        Finder({ events += it.name to it }, { events += it to null }, loopback = true).use { finder ->
            finder.start()
            var service = publish("aaa")
            try {
                val device = next()!!
                assertEquals(listOf("av2", "03", "aaa", 47100), listOf(device.room, device.seat, device.boot, device.port))
                finder.resolve("av2-03")
                assertEquals("aaa", next()!!.boot)
                service.destroy()
                assertNull(next())
                service = publish("bbb")
                assertEquals("bbb", next()!!.boot)
            } finally {
                service.destroy()
            }
        }
    }
}
