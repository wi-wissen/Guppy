// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.UpdateProgress
import io.github.wi_wissen.goldfish.config.Versions
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.net.InetAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The pupil side against a teacher made of bare messages. */
class PupilServiceTest {
    @get:Rule
    val limit: Timeout = Timeout.seconds(45)

    private val school = TestKeys.school()
    private val device = FakeDevice()
    private val service = PupilService(pupilConfig(school), device, Pictures, loopback = true)
    private val ssh = TeacherSsh(TeacherPermission.WithSchoolKey(school), javax.net.SocketFactory.getDefault())
    private val open = ArrayList<AutoCloseable>()

    @Before
    fun start() = service.start()

    @After
    fun closeAll() {
        open.forEach(AutoCloseable::close)
        ssh.close()
        service.close()
    }

    private fun connect(command: String? = null) =
        ssh.connect("r204-07", InetAddress.getByName("127.0.0.1"), service.port, command).also(open::add)

    private inner class Teacher : AutoCloseable {
        val messages = LinkedBlockingQueue<Message>()
        val connection = connect()
        init {
            thread(isDaemon = true) {
                val reader = MessageReader(connection.input, MAX_PAYLOAD)
                try { while (true) messages += reader.next() ?: break } catch (_: java.io.IOException) { }
            }
        }

        fun say(line: String) {
            connection.output.write("$line\n".toByteArray())
            connection.output.flush()
        }

        fun message(what: String, fits: (Message) -> Boolean): Message {
            val end = System.nanoTime() + 6_000_000_000
            while (true) {
                val message = messages.poll(end - System.nanoTime(), TimeUnit.NANOSECONDS) ?: throw AssertionError("not heard: $what")
                if (fits(message)) return message
            }
        }

        fun state(key: String, value: Any?) = message("$key = $value") { it.header["type"] == "state" && it.header[key] == value }.header
        override fun close() = connection.close()
    }

    @Test
    fun `remote control is offered only while the tablet is able to`() {
        val teacher = Teacher()
        fun offered(state: Map<String, Any?>) = "control" in state["features"] as List<*>
        assertTrue(offered(teacher.state("type", "state")))
        service.setAble(Feature.CONTROL, false)
        teacher.message("without it") { it.header["type"] == "state" && !offered(it.header) }
        service.setAble(Feature.CONTROL, true)
        teacher.message("with it") { it.header["type"] == "state" && offered(it.header) }
    }

    @Test
    fun `the first state says what the tablet is`() {
        val state = Teacher().state("type", "state")
        assertEquals("android", state["platform"])
        assertEquals("lock internet webfilter drives localsend storage media reboot reset kiosk sign show control", (state["features"] as List<*>).joinToString(" "))
        assertEquals(listOf("r204", "07", false, "", "", emptyList<Any>()), listOf("room", "seat", "locked", "sign", "shown", "kiosk").map(state::get))
        assertEquals(listOf(emptyList<Any>(), "", false), listOf("kiosk_addresses", "kiosk_set", "kiosk_home").map(state::get))
        assertEquals(
            mapOf("home" to true, "sets" to listOf("Klassenarbeit", "Leer"), "pages" to listOf(mapOf("address" to "https://anton.example/a?b=1", "name" to "ANTON")), "icons" to true),
            state["kiosk_offers"],
        )
        assertEquals(listOf(mapOf("package" to "org.example.maths", "name" to "Mathe"), mapOf("package" to "org.example.text", "name" to "Text")), state["kiosk_apps"])
        eventually("connected") { service.state.value.takeIf { it.connected } }
    }

    @Test
    fun `lock and blocks reach the device, and the state says what is in force`() {
        device.broken += Block.LOCALSEND
        val teacher = Teacher()
        teacher.say("""{"cmd":"lock"}""")
        teacher.state("locked", true)
        assertEquals("locked true", device.next())
        teacher.say("""{"cmd":"lock"}""")                      // again: nothing new for the device, but an answer
        teacher.state("locked", true)
        teacher.say("""{"cmd":"unlock"}""")
        teacher.state("locked", false)
        assertEquals("locked false", device.next())
        for (block in Block.entries - Block.WEBFILTER - Block.LOCALSEND) {
            teacher.say("""{"cmd":"${block.id}","on":true}""")
            teacher.state(block.id, true)
            assertEquals("${block.id} true", device.next())
        }
        teacher.say("""{"cmd":"localsend","on":true}""")
        assertEquals("localsend true", device.next())
        teacher.state("localsend", false)
        teacher.say("""{"cmd":"webfilter","on":true,"settings":{"mode":"allow","allow":["HTTP://Example.org/x/"],"evil":1}}""")
        teacher.state("webfilter", true)
        assertEquals("""webfilter true {"mode":"allow","categories":[],"block":[],"allow":["example.org/x"]}""", device.next())
        assertEquals(Block.entries.toSet() - Block.LOCALSEND, service.state.value.blocks)
        teacher.say("""{"cmd":"internet","on":false}""")
        teacher.state("internet", false)
    }

    @Test
    fun `lock and kiosk that the app changed itself`() {
        // The app started its service anew while the lock page and a kiosk were there.
        service.lockChanged(true)
        service.kioskChanged(Restriction(listOf("org.example.maths")))
        val teacher = Teacher()
        val state = teacher.state("locked", true)
        assertEquals(listOf("org.example.maths"), state["kiosk"])
        teacher.say("""{"cmd":"unlock"}""")
        assertEquals("locked false", device.next())
        teacher.state("locked", false)
        // Locked, then opened by the tablet: the switch works at once.
        teacher.say("""{"cmd":"lock"}""")
        assertEquals("locked true", device.next())
        teacher.state("locked", true)
        service.lockChanged(false)
        teacher.state("locked", false)
        teacher.say("""{"cmd":"lock"}""")
        assertEquals("locked true", device.next())
        teacher.state("locked", true)
    }

    @Test
    fun `start page, a list of the school and websites`() {
        val teacher = Teacher()
        teacher.say("""{"cmd":"kiosk","home":true,"packages":["org.example.maths"],"minutes":45}""")
        assertEquals("kiosk [] home 45", device.next())
        teacher.state("kiosk_home", true)
        teacher.say("""{"cmd":"kiosk","set":"Klassen\u202earbeit "}""")
        assertEquals("kiosk [] Klassenarbeit 60", device.next())
        assertEquals(listOf("org.example.text"), teacher.state("kiosk_set", "Klassenarbeit")["kiosk"])
        // None of these is the end of it.
        for (other in listOf("\"set\":\"Abitur\"", "\"set\":\"\"", "\"set\":5", "\"addresses\":[\"https://evil.example\"]", "\"addresses\":[\"file:///x\"]")) {
            teacher.say("""{"cmd":"kiosk",$other}""")
        }
        teacher.say("""{"cmd":"kiosk","packages":["org.example.maths"],"addresses":["https://anton.example/a?b=1","https://evil.example"],"minutes":5}""")
        assertEquals("kiosk [org.example.maths] [https://anton.example/a?b=1] 5", device.next())
        assertEquals("", teacher.state("kiosk_addresses", listOf("https://anton.example/a?b=1"))["kiosk_set"])
        teacher.say("""{"cmd":"kiosk","set":"Leer"}""")
        assertEquals("kiosk [] Leer 60", device.next())
        assertEquals("", teacher.state("kiosk", emptyList<Any>())["kiosk_set"])
    }

    @Test
    fun `a teacher's device that knows only apps`() {
        val teacher = Teacher()
        val state = teacher.state("type", "state")
        // What such a device reads has not changed its shape.
        assertEquals(listOf("org.example.maths", "org.example.text"), (state["kiosk_apps"] as List<*>).map { (it as Map<*, *>)["package"] })
        teacher.say("""{"cmd":"kiosk","packages":["org.example.maths"],"minutes":60}""")
        assertEquals("kiosk [org.example.maths] 60", device.next())
        teacher.state("kiosk", listOf("org.example.maths"))
        // Somebody else restricts the tablet to a website: here it looks like no app at all, and the end works all the same.
        service.kioskChanged(Restriction(addresses = listOf("https://anton.example/a?b=1")))
        teacher.state("kiosk", emptyList<Any>())
        teacher.say("""{"cmd":"kiosk","packages":[]}""")
        assertEquals("kiosk [] 60", device.next())
        teacher.state("kiosk_addresses", emptyList<Any>())
        assertTrue(teacher.messages.none { it.header["type"] == "icon" })
    }

    @Test
    fun `a website alone, and icons`() {
        val teacher = Teacher()
        teacher.say("""{"cmd":"kiosk","addresses":["https://anton.example/a?b=1"],"minutes":5}""")
        assertEquals("kiosk [] [https://anton.example/a?b=1] 5", device.next())
        assertEquals(emptyList<Any>(), teacher.state("kiosk_addresses", listOf("https://anton.example/a?b=1"))["kiosk"])
        // One has none, one breaks, one is not offered: the last one still comes, and so does what follows.
        teacher.say("""{"cmd":"kiosk-icons","packages":["org.example.maths","org.example.text","org.evil"],"addresses":["https://evil.example","https://anton.example/a?b=1"]}""")
        val icon = teacher.message("the icon") { it.header["type"] == "icon" }
        assertEquals("https://anton.example/a?b=1", icon.header["address"])
        assertArrayEquals(ICON, iconPixels(icon.payload))
        teacher.say("""{"cmd":"lock"}""")
        teacher.state("locked", true)
        assertTrue(teacher.messages.none { it.header["type"] == "icon" })
    }

    @Test
    fun `reset, kiosk and restart`() {
        val teacher = Teacher()
        teacher.say("""{"cmd":"reset"}""")
        assertEquals("reset", device.next())
        teacher.say("""{"cmd":"kiosk","packages":["org.example.maths","org.evil","../x",5],"minutes":100000}""")
        assertEquals("kiosk [org.example.maths] 480", device.next())
        teacher.state("kiosk", listOf("org.example.maths"))
        teacher.say("""{"cmd":"kiosk","packages":["org.evil"]}""")          // nothing of it is offered: not the end of the kiosk
        teacher.state("kiosk", listOf("org.example.maths"))
        service.kioskEnded()
        teacher.state("kiosk", emptyList<Any>())
        teacher.say("""{"cmd":"kiosk","packages":[]}""")
        assertEquals("kiosk [] 60", device.next())
        teacher.say("""{"cmd":"power","action":"poweroff"}""")               // not on Android
        teacher.say("""{"cmd":"power","action":"reboot"}""")
        teacher.message("the goodbye") { it.header == mapOf("type" to "power", "action" to "reboot") }
        assertEquals("reboot", device.next())
        assertTrue(device.calls.isEmpty())
    }

    @Test
    fun `signs only while a teacher is connected`() {
        assertFalse(service.setSign(Sign.QUESTION))
        val teacher = Teacher()
        teacher.state("type", "state")
        assertTrue(service.setSign(Sign.QUESTION))
        teacher.state("sign", "question")
        val versions = Versions("Guppy 0.1.0", UpdateProgress.LOADING, "13", LocalDate.parse("2026-01-05"), UpdateProgress.WAITING, LocalDate.parse("2026-12-30"), LocalDate.parse("2026-02-02"))
        service.setVersions(versions)
        assertEquals(versions, Versions.read(teacher.state("versions", versions.toMap())["versions"]))
        service.setUser("anna.k\n")
        assertEquals("anna.k", teacher.state("user", "anna.k")["user"])
        teacher.say("""{"cmd":"clear-sign"}""")
        teacher.state("sign", "")
        service.setSign(Sign.DONE)
        teacher.close()
        eventually("alone") { service.state.value.takeIf { !it.connected && it.sign == null } }
    }

    @Test
    fun `overview pictures only when wanted and changed`() {
        val teacher = Teacher()
        teacher.say("""{"cmd":"pictures","on":false}""")
        Thread.sleep(PupilService.PICTURES_GRACE_MILLIS + 200)
        assertEquals(CaptureDemand.NONE, service.state.value.capture)
        teacher.say("""{"cmd":"pictures","on":true}""")
        eventually("capture") { service.state.value.takeIf { it.capture == CaptureDemand.OVERVIEW && it.viewed && !it.controlled } }
        service.offerFrame(Pictures.screen(1200, 1920, 1))
        val first = teacher.message("a picture") { it.header["type"] == "frame" }
        ImageHeader.read(first.payload!!)!!.let { assertEquals(300 to 480, it.width to it.height) }
        repeat(5) { service.offerFrame(Pictures.screen(1200, 1920, 1)) }
        service.offerFrame(Pictures.screen(1200, 1920, 2))                    // comes, but not before its second
        teacher.message("the next picture") { it.header["type"] == "frame" }
        assertEquals(2, device.thumbnails.size)
        assertTrue(device.thumbnails[1] - device.thumbnails[0] >= 990_000_000)
        assertNull(teacher.messages.poll(1300, TimeUnit.MILLISECONDS)?.header?.takeIf { it["type"] == "frame" })
        val second = Teacher()                                                // gets the last one at once
        second.message("the last picture") { it.header["type"] == "frame" }
        teacher.say("""{"cmd":"pictures","on":false}""")
        second.close()
        teacher.state("picture", "paused")
        eventually("no capture") { service.state.value.takeIf { it.capture == CaptureDemand.NONE } }
    }

    @Test
    fun `large view with control, not while locked`() {
        val teacher = Teacher()
        val frames = LinkedBlockingQueue<Frame>()
        val connection = connect("view control")
        val client = RfbClient(connection.input, connection.output, Pictures, frames::add)
        thread(isDaemon = true) { try { client.run() } catch (_: java.io.IOException) { } }
        eventually("controlled") { service.state.value.takeIf { it.controlled && it.capture == CaptureDemand.FULL } }
        val screen = Pictures.screen(1280, 800, 3)
        service.offerFrame(screen)
        assertTrue(Pictures.difference(frames.poll(5, TimeUnit.SECONDS)!!, screen) < 3)
        client.pointer(1, 100, 200)
        client.pointer(0, 101, 200)
        assertEquals("Press(x=100, y=200)", device.next())
        assertEquals("Tap(x=100, y=200)", device.next())
        client.key(true, 'ä'.code)
        assertEquals("Text(text=ä)", device.next())
        teacher.say("""{"cmd":"lock"}""")
        teacher.state("locked", true)
        assertEquals("locked true", device.next())
        assertFalse(service.state.value.controlled)
        client.pointer(1, 100, 200)
        client.pointer(0, 100, 200)
        Thread.sleep(1000)                                                    // two connections: no order between them
        teacher.say("""{"cmd":"unlock"}""")
        assertEquals("locked false", device.next())
        client.key(true, 'x'.code)
        assertEquals("Text(text=x)", device.next())
        // The teacher's screen in full screen takes the input away like the lock, as on Goldfish OS.
        teacher.say("""{"cmd":"show","mode":"fullscreen"}""")
        teacher.state("shown", "fullscreen")
        assertFalse(service.state.value.controlled)
        client.key(true, 'y'.code)
        client.pointer(1, 100, 200)
        client.pointer(0, 100, 200)
        Thread.sleep(1000)
        teacher.say("""{"cmd":"show","mode":"off"}""")
        teacher.state("shown", "")
        client.key(true, 'z'.code)
        assertEquals("Text(text=z)", device.next())
        connection.close()
        eventually("no view") { service.state.value.takeIf { !it.controlled && it.capture != CaptureDemand.FULL } }
    }

    @Test
    fun `the device setup is neither seen nor controlled`() {
        val teacher = Teacher()
        teacher.say("""{"cmd":"pictures","on":true}""")
        val frames = LinkedBlockingQueue<Frame>()
        val connection = connect("view control")
        val client = RfbClient(connection.input, connection.output, Pictures, frames::add)
        thread(isDaemon = true) { try { client.run() } catch (_: java.io.IOException) { } }
        eventually("controlled") { service.state.value.takeIf { it.controlled } }
        val before = Pictures.screen(1280, 800, 3)
        service.offerFrame(before)
        assertTrue(Pictures.difference(frames.poll(5, TimeUnit.SECONDS)!!, before) < 3)
        val neutral = Frame(IntArray(1280 * 800) { 0xFF1B2B4B.toInt() }, 1280, 800)

        service.setPrivate(true)
        teacher.state("picture", "private")
        assertFalse(service.state.value.controlled)
        val setup = Pictures.screen(1280, 800, 5)
        service.offerFrame(setup)
        eventually("the neutral picture") { frames.poll()?.takeIf { Pictures.difference(it, neutral) < 3 } }
        client.key(true, 'y'.code)
        client.pointer(1, 100, 200)
        client.pointer(0, 100, 200)

        // Closed: a picture of the setup that comes late is not shown, the last one of the time after is.
        service.setPrivate(false)
        service.offerFrame(setup)
        val after = Pictures.screen(1280, 800, 7)
        service.offerFrame(after)
        assertFalse("still private", service.state.value.controlled)
        val seen = ArrayList<Frame>()
        eventually("the screen again") { frames.poll()?.also(seen::add)?.takeIf { Pictures.difference(it, after) < 3 } }
        assertTrue("the setup was never sent", seen.none { Pictures.difference(it, setup) < 3 })
        teacher.state("picture", "ok")
        client.key(true, 'z'.code)
        assertEquals("Text(text=z)", device.next())
        connection.close()
    }

    @Test
    fun `sleeping says goodbye, refuses everybody and changes nothing in force`() {
        val teacher = Teacher()
        teacher.say("""{"cmd": "lock"}""")
        teacher.state("locked", true)
        service.rest()
        teacher.message("the goodbye") { it.header["type"] == "sleep" }
        eventually("the end of the connection") { teacher.connection.input.read().takeIf { it < 0 } }
        assertTrue(runCatching { connect() }.isFailure)
        assertTrue(service.state.value.locked)
        service.wake()
        val back = Teacher()
        back.state("locked", true)
        assertEquals("locked true", device.next())
        assertTrue(device.calls.isEmpty())
    }

    @Test
    fun `a sign outlives a short sleep, and goes if no teacher comes back`() {
        val teacher = Teacher()
        teacher.state("locked", false)
        assertTrue(service.setSign(Sign.QUESTION))
        service.rest()
        eventually("alone") { service.state.value.takeIf { !it.connected } }
        service.wake()
        Thread.sleep(8_000)
        service.rest() // the time begins anew with the last waking
        service.wake()
        Thread.sleep(PupilService.RETURN_MILLIS - 5_000)
        assertEquals(Sign.QUESTION, service.state.value.sign)
        eventually("nobody came", 10) { service.state.value.takeIf { it.sign == null } }
    }

    @Test
    fun `a dark screen has no picture, whatever still arrives`() {
        val teacher = Teacher()
        teacher.say("""{"cmd": "pictures", "on": true}""")
        teacher.state("picture", "starting")
        val frame = Frame(IntArray(64 * 40) { 0xff336699.toInt() }, 64, 40)
        service.offerFrame(frame)
        teacher.state("picture", "ok")
        service.setScreenOn(false)
        teacher.state("picture", "off")
        service.offerFrame(frame) // the last one, on its way when the screen went off
        service.setPicture(PictureState.OK)
        service.setUser("anna")
        assertEquals("off", teacher.state("user", "anna")["picture"])
        service.setScreenOn(true)
        teacher.state("picture", "starting")
        service.offerFrame(frame)
        teacher.state("picture", "ok")
    }

    @Test
    fun `watching brings no input`() {
        val connection = connect("view watch")
        val frames = LinkedBlockingQueue<Frame>()
        val client = RfbClient(connection.input, connection.output, Pictures, frames::add)
        thread(isDaemon = true) { try { client.run() } catch (_: java.io.IOException) { } }
        eventually("viewed") { service.state.value.takeIf { it.viewed && !it.controlled } }
        service.offerFrame(Pictures.screen(640, 400, 3))
        assertNotNull(frames.poll(5, TimeUnit.SECONDS))
        client.pointer(1, 1, 1)
        client.pointer(0, 1, 1)
        client.key(true, 'x'.code)
        Thread.sleep(300)
        assertTrue(device.calls.isEmpty())
    }

    @Test
    fun `the teacher's screen in full screen and in a window`() {
        val screen = Pictures.screen(1280, 800, 5)
        fun send(): Outgoing {
            val connection = connect("view show")
            val broadcast = Broadcast(Pictures, "r204-lehrer").also { it.offer(screen) }
            thread(isDaemon = true) { try { broadcast.Receiver(connection.input, connection.output).serve() } catch (_: java.io.IOException) { } }
            thread(isDaemon = true) { repeat(400) { broadcast.pump(); Thread.sleep(20) } }
            return connection
        }
        send()                                                                // without the command: refused
        Thread.sleep(300)
        assertNull(service.shown.value)
        val teacher = Teacher()
        teacher.say("""{"cmd":"show","mode":"fullscreen"}""")
        teacher.state("shown", "fullscreen")
        val connection = send()
        val shown = eventually("the picture") { service.shown.value }
        assertEquals("r204-lehrer" to ShowMode.FULLSCREEN, shown.teacher to shown.mode)
        assertTrue(Pictures.difference(shown.frame, screen) < 3)
        connection.close()                                                    // the cover stays
        Thread.sleep(300)
        assertEquals(ShowMode.FULLSCREEN, service.state.value.showing)
        teacher.say("""{"cmd":"show","mode":"window"}""")
        teacher.state("shown", "window")
        send()
        eventually("the window") { service.shown.value?.takeIf { it.mode == ShowMode.WINDOW } }
        service.closeShownWindow()
        teacher.state("shown", "")
        assertNull(service.shown.value)
        teacher.say("""{"cmd":"show","mode":"fullscreen"}""")
        teacher.state("shown", "fullscreen")
        teacher.close()                                                       // no teacher, no cover
        eventually("the end") { service.state.value.takeIf { it.showing == null } }
    }

    @Test
    fun `rubbish ends only its own connection`() {
        val good = Teacher()
        for (line in listOf("nonsense", "[1]", "{\"size\":-1}", "{\"size\":99999999999}", "[".repeat(5000), "x".repeat(70_000))) {
            val bad = Teacher()
            bad.say(line)
            assertEquals(line.take(20), true, eventually("the end of the connection") { bad.connection.takeIf { it.closed }?.let { true } })
        }
        for (line in listOf("{}", "{\"cmd\":5}", "{\"cmd\":\"lock\",\"size\":4}\nabc", "{\"cmd\":\"kiosk\"}", "{\"cmd\":\"show\",\"mode\":[1]}", "{\"cmd\":\"nothing\"}")) good.say(line)
        good.say("""{"cmd":"internet","on":true}""")
        good.state("internet", true)
        assertEquals(true, service.state.value.locked)
    }
}
