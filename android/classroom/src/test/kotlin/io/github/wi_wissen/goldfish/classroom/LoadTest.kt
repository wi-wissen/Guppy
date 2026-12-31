// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.server.Connections
import io.github.wi_wissen.goldfish.server.DeviceIdentity
import io.github.wi_wissen.goldfish.server.FoundServer
import io.github.wi_wissen.goldfish.server.Inventory
import io.github.wi_wissen.goldfish.server.ServerState
import io.github.wi_wissen.goldfish.server.ServerSync
import io.github.wi_wissen.goldfish.server.SyncResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/** A school with 800 tablets, simulated on one computer. Only with GUPPY_LOAD=1; prints what it measured. */
class LoadTest {
    @get:Rule
    val limit: Timeout = Timeout.seconds(170)

    @Before
    fun asked() = assumeTrue("GUPPY_LOAD=1", System.getenv("GUPPY_LOAD") == "1")

    /** Answers for many devices from one socket, as many Announcers would. */
    private class Crowd(private val names: List<String>, private val port: Int) : Mdns("crowd", loopback = true) {
        private val known = HashMap<InetAddress, HashSet<String>>()

        override fun restarted() = Unit
        override fun received(message: DnsMessage, from: InetSocketAddress) {
            if (message.response) return
            val heard = known.getOrPut(from.address) { HashSet() }
            message.answers.forEach { (it.data as? DnsMessage.Pointer)?.target?.firstOrNull()?.let(heard::add) }
            for (question in message.questions) {
                val asked = when {
                    same(question.name, SERVICE) -> names
                    question.name.size == 4 && question.name[0] in names -> listOf(question.name[0])
                    else -> continue
                }
                // Every device answers for itself, spread over 100 ms, if the asker does not know it.
                asked.chunked(80).forEachIndexed { index, part -> later((if (message.more) 450 else 0) + index * 10L) { part.filter { it !in heard }.forEach(::tell) } }
            }
        }

        private fun tell(name: String) = send { addresses ->
            val instance = listOf(name) + SERVICE
            val host = listOf(name, "local")
            DnsMessage(response = true, answers = listOf(DnsMessage.Record(SERVICE, DnsMessage.PTR, DnsMessage.Pointer(instance), 4500)), additionals = listOf(
                DnsMessage.Record(instance, DnsMessage.SRV, DnsMessage.Service(port, host), 120, true),
                DnsMessage.Record(instance, DnsMessage.TXT, DnsMessage.Text(mapOf("room" to name.substringBefore('-'), "seat" to name.substringAfter('-'), "boot" to "1")), 4500, true),
            ) + addresses.map { DnsMessage.Record(host, DnsMessage.A, DnsMessage.Address(it), 120, true) })
        }
    }

    /** Every tablet calls from an address of its own, as in a school: the server limits the connections per address. */
    private class OwnAddress(number: Int) : SocketFactory() {
        private val address = InetAddress.getByName("127.1.${number / 250}.${number % 250 + 1}")

        override fun createSocket(): Socket = Socket().apply { bind(InetSocketAddress(address, 0)) }
        override fun createSocket(host: String, port: Int) = connected(InetAddress.getByName(host), port)
        override fun createSocket(host: String, port: Int, from: InetAddress, fromPort: Int) = connected(InetAddress.getByName(host), port)
        override fun createSocket(host: InetAddress, port: Int) = connected(host, port)
        override fun createSocket(host: InetAddress, port: Int, from: InetAddress, fromPort: Int) = connected(host, port)

        private fun connected(host: InetAddress, port: Int) = createSocket().apply { connect(InetSocketAddress(host, port)) }
    }

    private fun usedMegabytes(): Long {
        repeat(3) { System.gc(); Thread.sleep(50) }
        return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() } / 1_000_000
    }

    @Test
    fun `a teacher in a school of 800 with 32 tablets in the room`() {
        val school = TestKeys.school()
        // 24 rooms of 32 in other rooms, which only announce themselves; the room of the teacher is real.
        val others = (1..24).flatMap { room -> (1..32).map { "x$room-%02d".format(it) } }
        val pupils = (1..32).map { seat -> FakeDevice().let { it to PupilService(pupilConfig(school, "load-%02d".format(seat)), it, Pictures, loopback = true) } }
        val before = usedMegabytes()
        Crowd(others, 1).use { crowd ->
            crowd.start()
            pupils.forEach { it.second.start() }
            Thread.sleep(1500)
            val start = System.nanoTime()
            fun seconds() = "%.1f s".format((System.nanoTime() - start) / 1e9)
            Classroom(ClassroomSettings(TeacherPermission.WithSchoolKey(school), "load-lehrer", "load"), Pictures, true, 1500).use { teacher ->
                teacher.start()
                eventually("all connected", 40) { teacher.state.value.devices.takeIf { all -> all.size == 32 && all.all { it.connection == Connection.CONNECTED && it.platform == "android" } } }
                println("LOAD 32 tablets connected after ${seconds()}")
                eventually("all rooms", 20) { teacher.state.value.rooms.takeIf { rooms -> rooms.count { it.startsWith("x") } == 24 } }
                println("LOAD all 25 rooms known after ${seconds()}")
                val locked = System.nanoTime()
                teacher.setRoom(RoomSwitch.Lock, true)
                eventually("all locked") { teacher.state.value.switches.getValue(RoomSwitch.Lock).takeIf { it.on && it.count == null } }
                println("LOAD 32 locked in ${(System.nanoTime() - locked) / 1_000_000} ms")
                teacher.setRoom(RoomSwitch.Lock, false)
                eventually("pictures wanted") { pupils.all { it.second.state.value.capture == CaptureDemand.OVERVIEW }.takeIf { it } }
                pupils.forEachIndexed { index, pupil -> pupil.second.offerFrame(Pictures.screen(1280, 800, index)) }
                eventually("32 pictures", 20) { teacher.state.value.devices.all { it.thumbnail != null }.takeIf { it } }
                println("LOAD 32 overview pictures shown after ${seconds()}")
                val shown = System.nanoTime()
                teacher.show.start(ShowMode.FULLSCREEN)
                teacher.show.offerFrame(Pictures.screen(1920, 1200, 99))
                eventually("the teacher's screen on all", 30) { pupils.all { it.second.shown.value != null }.takeIf { it } }
                println("LOAD the teacher's screen on 32 tablets in ${(System.nanoTime() - shown) / 1_000_000} ms, ${usedMegabytes() - before} MB for both sides")
                teacher.show.stop()
            }
        }
        pupils.forEach { it.second.close() }
    }

    @Test
    fun `every one of 800 devices is found`() {
        val names = (1..25).flatMap { room -> (1..32).map { "x$room-%02d".format(it) } }
        Crowd(names, 1).use { crowd ->
            crowd.start()
            Thread.sleep(500)
            val found = ConcurrentHashMap.newKeySet<String>()
            val start = System.nanoTime()
            Finder({ found += it.name }, { }, loopback = true).use { finder ->
                finder.start()
                val sizes = ArrayList<Int>()
                eventually("800 devices", 30) { Thread.sleep(200); sizes += found.count(names::contains); found.containsAll(names).takeIf { it } }
                println("LOAD 800 devices found in ${(System.nanoTime() - start) / 1_000_000} ms, every 200 ms: $sizes")
            }
        }
    }

    @Test
    fun `800 tablets pair with the school server, report and get their settings`() {
        val key = Base64.getEncoder().encodeToString(DeviceKey.generate().seed)
        val pool = Executors.newFixedThreadPool(32)
        SchoolServerPeer("127.0.0.4", key).use { server ->
            server.distribute("""{"version":1,"wifi":{"ssid":"Schule","password":"example WLAN 1"}}""")
            val slowest = ConcurrentHashMap<String, Long>()
            fun timed(what: String, block: () -> SyncResult): SyncResult {
                val start = System.nanoTime()
                return block().also { slowest.merge(what, (System.nanoTime() - start) / 1_000_000, ::maxOf); it.problem?.let { problem -> throw problem } }
            }
            val start = System.nanoTime()
            val done = pool.invokeAll((1..800).map { number ->
                Callable {
                    val name = "r%d-%02d".format(number / 32, number % 32)
                    val sync = ServerSync(DeviceIdentity("tablet$number", name), Connections(OwnAddress(number))) { listOf(FoundServer("r12-01", listOf(server.address), setOf("server"))) }
                    val inventory = Inventory(name.substringBefore('-'), name.substringAfter('-'))
                    val first = timed("pair, report, settings") { sync.run(ServerState.EMPTY, server.config, inventory) }
                    val state = first.state.applied(checkNotNull(first.settings))
                    val second = timed("report, nothing new") { sync.run(state, server.config, inventory) }
                    second.settings == null && second.state.pairing?.fingerprint == server.fingerprint
                }
            }, 150, TimeUnit.SECONDS)
            pool.shutdownNow()
            assertEquals(800, done.count { !it.isCancelled && it.get() })
            println("LOAD 800 tablets paired, got their settings and came again in ${(System.nanoTime() - start) / 1_000_000_000} s with 32 at a time; slowest in ms: ${slowest.toSortedMap()}")
            assertTrue((server.devices() as Map<*, *>).size >= 800)
        }
    }
}
