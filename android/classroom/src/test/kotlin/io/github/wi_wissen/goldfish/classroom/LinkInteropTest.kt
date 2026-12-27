// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.ServerSocketChannel
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Our pupil side against the original teacher side: goldfish-classroom-link, which holds the connections of the app
 * Klassenraum with OpenSSH's client. This test takes the place of the app.
 */
class LinkInteropTest {
    @get:Rule
    val limit: Timeout = Timeout.seconds(30)

    private val pem = TestKeys.pem()
    private val school = TestKeys.school(pem)
    private val device = FakeDevice()
    private lateinit var service: PupilService
    private lateinit var folder: File
    private lateinit var link: Process
    private val messages = LinkedBlockingQueue<Message>()

    @Before
    fun start() {
        Goldfish.need()
        Goldfish.need(Goldfish.has("ssh") && Goldfish.has("ssh-keygen"), "OpenSSH")
        folder = Goldfish.folder()
        service = PupilService(pupilConfig(school), device, Pictures, loopback = true).also { it.start() }
        secret("key", pem)
        File(folder, "known_hosts").writeText("@cert-authority * ${school.publicKeyLine()}\n")
    }

    @After
    fun stop() {
        if (::link.isInitialized) link.destroy()
        if (::service.isInitialized) service.close()
        if (::folder.isInitialized) folder.deleteRecursively()
    }

    private fun secret(name: String, text: String) {
        java.nio.file.Files.createFile(
            File(folder, name).toPath(),
            java.nio.file.attribute.PosixFilePermissions.asFileAttribute(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")),
        )
        File(folder, name).writeText(text)
    }

    private fun run(vararg command: String) =
        assertEquals(command.joinToString(" "), 0, ProcessBuilder(*command).inheritIO().start().waitFor())

    private fun startLink() {
        link = Goldfish.script("link_peer.py", folder.path).start()
        thread(isDaemon = true) {
            val reader = MessageReader(link.inputStream, MAX_PAYLOAD)
            try { while (true) messages += reader.next() ?: break } catch (_: java.io.IOException) { }
        }
        hear("ready") { it.header["type"] == "ready" }
    }

    private fun say(header: Map<String, Any?>, payload: ByteArray? = null) = synchronized(link) {
        link.outputStream.write(Message(header, payload).encode())
        link.outputStream.flush()
    }

    private fun send(vararg message: Pair<String, Any?>) =
        say(mapOf("cmd" to "send", "name" to "r204-07", "message" to mapOf(*message)))

    private fun hear(what: String, fits: (Message) -> Boolean): Message {
        val end = System.nanoTime() + 8_000_000_000
        val heard = ArrayList<Any?>()
        while (true) {
            val message = messages.poll(end - System.nanoTime(), TimeUnit.NANOSECONDS) ?: throw AssertionError("not heard: $what, but $heard")
            if (fits(message)) return message
            heard += message.header
        }
    }

    private fun state(key: String, value: Any?) = hear("$key = $value") { it.header["type"] == "state" && it.header[key] == value }.header

    private fun connect(name: String = "r204-07") =
        say(mapOf("cmd" to "connect", "name" to name, "address" to "127.0.0.1", "port" to service.port))

    private fun connected() {
        startLink()
        connect()
        hear("connected") { it.header["type"] == "connected" }
        assertEquals("android", state("locked", false)["platform"])
    }

    @Test
    fun `everything the app of Goldfish OS sends today`() {
        connected()
        send("cmd" to "lock")
        state("locked", true)
        send("cmd" to "unlock")
        state("locked", false)
        for (block in Block.entries) {
            val filter = mapOf("mode" to "block", "categories" to listOf("ai"), "block" to listOf("example.net"), "allow" to emptyList<String>())
            if (block == Block.WEBFILTER) send("cmd" to block.id, "on" to true, "settings" to filter) else send("cmd" to block.id, "on" to true)
            state(block.id, true)
        }
        service.setSign(Sign.SLOWER)
        state("sign", "slower")
        send("cmd" to "clear-sign")
        state("sign", "")
        send("cmd" to "pictures", "on" to true)
        eventually("capture") { service.state.value.takeIf { it.capture == CaptureDemand.OVERVIEW } }
        service.offerFrame(Pictures.screen(1920, 1200, 1))
        val frame = hear("a picture") { it.header["type"] == "frame" }
        assertEquals("thumb", frame.header["kind"])
        assertEquals(480 to 300, ImageHeader.read(frame.payload!!)!!.let { it.width to it.height })
        send("cmd" to "power", "action" to "poweroff")       // an old teacher PC offers it; nothing happens
        send("cmd" to "power", "action" to "reboot")
        hear("the goodbye") { it.header["type"] == "power" && it.header["action"] == "reboot" }
        val calls = generateSequence { device.calls.poll(2, TimeUnit.SECONDS) }.toList()
        assertEquals(listOf("locked true", "locked false", "internet true"), calls.take(3))
        assertTrue(calls.any { it.startsWith("webfilter true") && "example.net" in it })
        assertEquals("reboot", calls.last())
        say(mapOf("cmd" to "disconnect", "name" to "r204-07"))
        eventually("disconnected") { service.state.value.takeIf { !it.connected } }
    }

    @Test
    fun `reset and kiosk, once goldfish-os lets them through`() {
        // Skipped even where interoperability is required: the pull request in goldfish-os may still be open.
        assumeTrue("\"kiosk\"" in File(Goldfish.classroom, "goldfish-classroom-link").readText())
        connected()
        send("cmd" to "kiosk", "packages" to listOf("org.example.maths"), "minutes" to 45)
        state("kiosk", listOf("org.example.maths"))
        assertEquals("kiosk [org.example.maths] 45", device.next())
        if ("kiosk_command" in File(Goldfish.classroom, "goldfish-classroom-link").readText()) {
            send("cmd" to "kiosk", "set" to "Klassenarbeit", "minutes" to 45)
            state("kiosk_set", "Klassenarbeit")
            assertEquals("kiosk [] Klassenarbeit 45", device.next())
            send("cmd" to "kiosk", "home" to true)
            state("kiosk_home", true)
            assertEquals("kiosk [] home 60", device.next())
            send("cmd" to "kiosk", "packages" to emptyList<String>(), "addresses" to listOf("https://anton.example/a?b=1"))
            state("kiosk_addresses", listOf("https://anton.example/a?b=1"))
            assertEquals("kiosk [] [https://anton.example/a?b=1] 60", device.next())
        }
        if ("kiosk-icons" in File(Goldfish.classroom, "goldfish-classroom-link").readText()) {
            send("cmd" to "kiosk-icons", "packages" to listOf("org.example.maths"), "addresses" to listOf("https://anton.example/a?b=1"))
            val icon = hear("an icon") { it.header["type"] == "icon" }
            assertEquals("https://anton.example/a?b=1", icon.header["address"])
            assertArrayEquals(iconBytes(ICON), icon.payload)
        }
        send("cmd" to "reset")
        assertEquals("reset", device.next())
    }

    @Test
    fun `large view and control through the app's helper`() {
        connected()
        say(mapOf("cmd" to "view", "name" to "r204-07", "mode" to "control", "id" to 7))
        val fromDevice = PipedOutputStream()
        val input = PipedInputStream(fromDevice, 1 shl 20)
        val toDevice = object : OutputStream() {
            override fun write(value: Int) = write(byteArrayOf(value.toByte()))
            override fun write(data: ByteArray, from: Int, size: Int) = say(mapOf("cmd" to "rfb", "name" to "r204-07"), data.copyOfRange(from, from + size))
        }
        val frames = LinkedBlockingQueue<Frame>()
        val client = RfbClient(input, toDevice, Pictures, frames::add)
        thread(isDaemon = true) { try { client.run() } catch (_: java.io.IOException) { } }
        thread(isDaemon = true) {
            while (true) {
                val message = messages.take()
                if (message.header["type"] == "rfb" && message.header["id"] == 7L) { fromDevice.write(message.payload!!); fromDevice.flush() }
            }
        }
        val screen = Pictures.screen(1920, 1200, 4)
        eventually("controlled") { service.state.value.takeIf { it.controlled } }
        service.offerFrame(screen)
        assertTrue(Pictures.difference(frames.poll(8, TimeUnit.SECONDS)!!, screen) < 3)
        client.key(true, 0xff1b)
        assertEquals("Key(key=BACK, ctrl=false, alt=false, shift=false)", device.next())
        say(mapOf("cmd" to "endview", "name" to "r204-07"))
        eventually("the end of the view") { service.state.value.takeIf { !it.controlled } }
    }

    @Test
    fun `a teacher PC shows its screen`() {
        connected()
        val screen = Pictures.screen(1366, 768, 6)
        val broadcast = Broadcast(Pictures, "r204-lehrer").also { it.offer(screen) }
        ServerSocketChannel.open(StandardProtocolFamily.UNIX).use { server ->
            server.bind(UnixDomainSocketAddress.of(File(folder, "show.sock").toPath()))
            send("cmd" to "show", "mode" to "fullscreen")
            say(mapOf("cmd" to "show", "name" to "r204-07"))
            val channel = server.accept()
            val input: InputStream = Channels.newInputStream(channel)
            thread(isDaemon = true) { try { broadcast.Receiver(input, Channels.newOutputStream(channel)).serve() } catch (_: java.io.IOException) { } }
            thread(isDaemon = true) { repeat(500) { broadcast.pump(); Thread.sleep(20) } }
            val shown = eventually("the picture") { service.shown.value }
            assertTrue(Pictures.difference(shown.frame, screen) < 3)
            send("cmd" to "show", "mode" to "off")
            eventually("the end") { service.state.value.takeIf { it.showing == null && service.shown.value == null } }
        }
    }

    @Test
    fun `a teacher with a certificate of the school server`() {
        // As goldfish_server_classroom.sign() does it.
        run("ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-C", "", "-f", "$folder/teacher-key")
        run("ssh-keygen", "-q", "-s", "$folder/key", "-I", "anna.k", "-n", "goldfish-classroom", "-O", "clear", "-V", "-5m:+1h", "$folder/teacher-key.pub")
        connected()
    }

    @Test
    fun `a certificate for something else, and a device of another name`() {
        run("ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-C", "", "-f", "$folder/teacher-key")
        run("ssh-keygen", "-q", "-s", "$folder/key", "-I", "server", "-n", "goldfish-power", "-V", "-5m:+1h", "$folder/teacher-key.pub")
        startLink()
        connect()
        val refused = hear("closed") { it.header["type"] == "closed" }
        assertTrue(refused.header.toString(), "Permission denied" in refused.header["reason"].toString())
        connect("r204-99")
        val stranger = hear("closed") { it.header["type"] == "closed" && it.header["name"] == "r204-99" }
        assertTrue(stranger.header.toString(), "ost key verification failed" in stranger.header["reason"].toString())
    }
}
