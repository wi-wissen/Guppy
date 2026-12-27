// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Teacher tablet and pupil tablets together, over mDNS, SSH and RFB on the loopback interface. */
class ClassroomTest {
    @get:Rule
    val limit: Timeout = Timeout.seconds(45)

    private val school = TestKeys.school()
    private val room = "c${ROOMS.incrementAndGet()}"
    private val open = CopyOnWriteArrayList<AutoCloseable>()
    private val events = CopyOnWriteArrayList<ClassroomEvent>()
    private val scope = CoroutineScope(Dispatchers.Default)

    @After
    fun closeAll() {
        scope.cancel()
        open.reversed().forEach(AutoCloseable::close)
    }

    private inner class Pupil(
        seat: String, boot: String = "1", features: Set<Feature> = Feature.ANDROID, offers: KioskOffers = KIOSK_OFFERS,
        locked: Boolean = false, kiosk: Restriction = Restriction.NONE,
    ) {
        val name = "$room-$seat"
        val device = FakeDevice()
        val service = PupilService(pupilConfig(school, name, boot, features = features, offers = offers), device, Pictures, loopback = true)
            .also { open += it; it.lockChanged(locked); it.kioskChanged(kiosk); it.start() }
        fun close() { service.close(); open -= service }
    }

    private fun teacher(permission: TeacherPermission = TeacherPermission.WithSchoolKey(school), settle: Long = 1500, known: List<KnownDevice> = emptyList()) =
        Classroom(ClassroomSettings(permission, "$room-lehrer", room, known = known), Pictures, true, settle).also { classroom ->
            open += classroom
            scope.launch(start = CoroutineStart.UNDISPATCHED) { classroom.events.collect(events::add) }
            classroom.start()
        }

    private fun Classroom.device(name: String, what: String = name, fits: (ClassroomDevice) -> Boolean = { it.connection == Connection.CONNECTED && it.platform == "android" }) =
        eventually(what, 12) { state.value.devices.firstOrNull { it.name == name && fits(it) } }

    @Test
    fun `tiles, pictures, signs and switches`() {
        val pupils = listOf(Pupil("10"), Pupil("2"), Pupil("3", features = Feature.ANDROID - Feature.DRIVES))
        val teacher = teacher()
        pupils.forEach { teacher.device(it.name) }
        assertEquals(listOf("$room-2", "$room-3", "$room-10"), teacher.state.value.devices.map { it.name })
        assertEquals(KIOSK_APPS, teacher.device("$room-2").kioskApps)
        eventually("pictures are wanted") { pupils.all { it.service.state.value.capture == CaptureDemand.OVERVIEW }.takeIf { it } }
        pupils[0].service.offerFrame(Pictures.screen(1920, 1200, 1))
        teacher.device("$room-10", "a picture") { it.thumbnail?.width == 480 && it.picture == PictureState.OK }
        teacher.setOverviewVisible(false)
        eventually("no pictures") { pupils.all { it.service.state.value.capture == CaptureDemand.NONE }.takeIf { it } }

        pupils[1].service.setSign(Sign.QUESTION)
        Thread.sleep(1100)
        pupils[0].service.setSign(Sign.DONE)
        teacher.device("$room-10", "second") { it.signOrder == 2 }
        teacher.device("$room-2", "first") { it.signOrder == 1 }
        eventually("both events") { events.filterIsInstance<ClassroomEvent.SignRaised>().takeIf { it.size == 2 } }
        teacher.clearSigns(listOf("$room-2"))
        teacher.device("$room-10", "now first") { it.signOrder == 1 }

        val drives = RoomSwitch.Blocked(Block.DRIVES)
        teacher.setDevice("$room-2", drives, true)
        val count = eventually("one of two") { teacher.state.value.switches.getValue(drives).count }
        assertEquals(SwitchState.Count(1, 2), count)              // the third does not offer it
        teacher.setRoom(drives, true)
        eventually("both") { teacher.state.value.switches.getValue(drives).takeIf { it.on && it.count == null } }
        assertTrue(pupils[2].device.calls.isEmpty())
        assertEquals(setOf("$room-10", "$room-2", "$room-3"), teacher.reset().toSet())
        assertEquals(emptyList<String>(), teacher.powerOff())
        assertEquals("reset", pupils[2].device.next())
        assertEquals(listOf("$room-3"), teacher.kiosk(listOf("$room-3"), Restriction(listOf("org.example.maths", "org.unknown")), 30))
        teacher.device("$room-3", "kiosk") { it.kiosk == Restriction(listOf("org.example.maths")) }
        assertEquals("kiosk [org.example.maths] 30", pupils[2].device.next())
        assertEquals(KIOSK_OFFERS, teacher.device("$room-3").kioskOffers)
        teacher.askKioskIcons()
        assertArrayEquals(ICON, eventually("the icon") { teacher.kioskIcons.value["https://anton.example/a?b=1"] })
        assertEquals(1, teacher.kioskIcons.value.size)
        assertEquals(listOf("$room-3"), teacher.kiosk(listOf("$room-3"), Restriction(set = "Klassenarbeit"), 30))
        assertEquals("kiosk [] Klassenarbeit 30", pupils[2].device.next())
        teacher.device("$room-3", "the set") { it.kiosk == Restriction(listOf("org.example.text"), set = "Klassenarbeit") }
        assertEquals(emptyList<String>(), teacher.kiosk(listOf("$room-3"), Restriction(set = "Abitur"), 30)) // not sent: nobody has it
        assertEquals(listOf("$room-3"), teacher.kiosk(listOf("$room-3"), Restriction.NONE, 30))
        assertEquals("kiosk [] 30", pupils[2].device.next())
        teacher.device("$room-3", "the end") { it.kiosk.isEmpty }
        teacher.setRoom(RoomSwitch.Blocked(Block.WEBFILTER), true)
        assertTrue("wikipedia" in pupils[2].device.next())
        eventually("filtered") { teacher.state.value.devices.all { Block.WEBFILTER in it.blocks }.takeIf { it } }
        teacher.setWebfilter(WebfilterSettings(WebfilterSettings.Mode.ALLOW, emptySet(), emptyList(), listOf("example.org")))
        assertTrue("\"allow\":[\"example.org\"]" in pupils[2].device.next())
    }

    @Test
    fun `a tablet that knows only apps, beside a new one`() {
        val old = Pupil("01", offers = KioskOffers())
        val new = Pupil("02")
        val teacher = teacher()
        listOf(old, new).forEach { teacher.device(it.name) }
        // It would take a list or the start page for the end of the restriction, so it hears nothing of them.
        for (wanted in listOf(Restriction(set = "Klassenarbeit"), Restriction(home = true), Restriction(addresses = listOf("https://anton.example/a?b=1")))) {
            assertEquals(listOf(new.name), teacher.kiosk(null, wanted, 30))
            assertTrue(new.device.next().startsWith("kiosk"))
        }
        teacher.askKioskIcons()
        // Of a mixed choice it gets the apps.
        assertEquals(2, teacher.kiosk(null, Restriction(listOf("org.example.maths"), listOf("https://anton.example/a?b=1")), 30).size)
        assertEquals("kiosk [org.example.maths] 30", old.device.next())
        assertEquals("kiosk [org.example.maths] [https://anton.example/a?b=1] 30", new.device.next())
        teacher.device(old.name, "in force") { it.kiosk == Restriction(listOf("org.example.maths")) }
        teacher.kiosk(null, Restriction.NONE, 30)
        assertEquals("kiosk [] 30", old.device.next())
        assertTrue(old.device.calls.isEmpty())
    }

    @Test
    fun `a tablet that cannot enforce a block says so`() {
        val pupil = Pupil("01")
        val teacher = teacher()
        assertEquals(emptySet<Gap>(), teacher.device(pupil.name).gaps)
        pupil.service.setGap(Gap.FILES, true)
        teacher.device(pupil.name, "the warning") { it.gaps == setOf(Gap.FILES) }
        eventually("the message") { events.firstOrNull { it == ClassroomEvent.Incomplete(pupil.name, setOf(Gap.FILES)) } }
        pupil.service.setGap(Gap.FILES, false)
        teacher.device(pupil.name, "the end") { it.gaps.isEmpty() }
        assertEquals(1, events.count { it is ClassroomEvent.Incomplete })
        // What a newer tablet knows is a warning, too. An older one says nothing.
        assertEquals(setOf(Gap.FILES, Gap.OTHER), Gap.read(listOf("files", "new", "newer", 5)))
        for (nothing in listOf(null, 5, "files", emptyList<Any>())) assertEquals(emptySet<Gap>(), Gap.read(nothing))
    }

    @Test
    fun `a restriction comes back after a restart for the time that is left`() {
        fun Pupil.restarted(boot: String): Pupil {
            close()
            Thread.sleep(300)
            return Pupil(name.substringAfter('-'), boot = boot)
        }
        val first = Pupil("01")
        val teacher = teacher()
        teacher.device(first.name)
        teacher.kiosk(null, Restriction(set = "Klassenarbeit"), 30)
        assertEquals("kiosk [] Klassenarbeit 30", first.device.next())
        teacher.device(first.name, "in force") { it.kiosk.set == "Klassenarbeit" }
        val second = first.restarted("2")
        assertEquals("kiosk [] Klassenarbeit 29", second.device.next())
        teacher.device(first.name, "again") { it.kiosk.set == "Klassenarbeit" && it.mark == Mark.RESTARTED }
        eventually("the message") { events.firstOrNull { it is ClassroomEvent.Reapplied && it.kiosk && it.switches.isEmpty() } }
        val late = Pupil("02")
        assertEquals("kiosk [] Klassenarbeit 29", late.device.next())

        // Lifted at the tablet or by a colleague: this teacher does not put it back.
        second.service.kioskEnded()
        teacher.device(first.name, "lifted") { it.kiosk.isEmpty }
        val third = second.restarted("3")
        teacher.device(first.name, "back") { it.connection == Connection.CONNECTED && it.mark == Mark.RESTARTED && it.kioskApps.isNotEmpty() }
        Thread.sleep(500)
        assertTrue(third.device.calls.isEmpty())

        // Ended, and at once another one: the end does not take the new one away.
        teacher.kiosk(null, Restriction.NONE, 30)
        teacher.kiosk(null, Restriction(listOf("org.example.maths")), 45)
        assertEquals("kiosk [] 30", third.device.next())
        assertEquals("kiosk [org.example.maths] 45", third.device.next())
        teacher.device(first.name, "the new one") { it.kiosk.packages == listOf("org.example.maths") }
        assertEquals("kiosk [org.example.maths] 44", third.restarted("4").device.next())
        teacher.kiosk(null, Restriction.NONE, 30)
        teacher.device(late.name, "the end") { it.kiosk.isEmpty }
        val last = late.restarted("2")
        teacher.device(late.name, "back") { it.connection == Connection.CONNECTED && it.mark == Mark.RESTARTED && it.kioskApps.isNotEmpty() }
        Thread.sleep(500)
        assertTrue(last.device.calls.isEmpty())
    }

    @Test
    fun `what a colleague lifts does not come back after a restart`() {
        val internet = RoomSwitch.Blocked(Block.INTERNET)
        for (room in listOf(false, true)) {
            val seats = if (room) listOf("21", "22") else listOf("11", "12")
            val pupils = seats.map { Pupil(it) }.toMutableList()
            val first = teacher(settle = 700)
            pupils.forEach { first.device(it.name) }
            // For one device, or for all: then the second teacher's switch of the room shows it as well.
            if (room) first.setRoom(internet, true) else first.setDevice(pupils[0].name, internet, true)
            pupils.take(if (room) 2 else 1).forEach { pupil -> first.device(pupil.name, "blocked") { Block.INTERNET in it.blocks } }
            val second = teacher(settle = 2500)
            pupils.forEach { second.device(it.name, "seen") { data -> data.connection == Connection.CONNECTED && data.kioskApps.isNotEmpty() } }
            Thread.sleep(3000)
            assertEquals(room, second.state.value.switches.getValue(internet).on)

            first.setDevice(pupils[0].name, internet, false)
            second.device(pupils[0].name, "lifted") { Block.INTERNET !in it.blocks }
            assertFalse(second.state.value.switches.getValue(internet).on)
            pupils[0].close()
            second.device(pupils[0].name, "gone") { it.connection != Connection.CONNECTED }
            pupils[0] = Pupil(seats[0], boot = "2")
            second.device(pupils[0].name, "back") { it.connection == Connection.CONNECTED && it.mark == Mark.RESTARTED && it.kioskApps.isNotEmpty() }
            first.device(pupils[0].name, "back") { it.connection == Connection.CONNECTED && it.mark == Mark.RESTARTED && it.kioskApps.isNotEmpty() }
            Thread.sleep(500)
            assertTrue("${pupils[0].device.calls}", pupils[0].device.calls.isEmpty())

            if (room) {
                // The other one still has it, and a restart is no way out of it.
                first.close()
                pupils[1].close()
                second.device(pupils[1].name, "gone") { it.connection != Connection.CONNECTED }
                pupils[1] = Pupil(seats[1], boot = "2")
                second.device(pupils[1].name, "blocked again") { it.mark == Mark.RESTARTED && Block.INTERNET in it.blocks }
            }
            closeAll()
            open.clear()
        }
    }

    @Test
    fun `a restart is no way out, and new devices are marked`() {
        val first = Pupil("01")
        val teacher = teacher(settle = 700)
        teacher.device(first.name)
        teacher.setRoom(RoomSwitch.Lock, true)
        teacher.device(first.name, "locked") { it.locked }
        teacher.setDevice(first.name, RoomSwitch.Blocked(Block.INTERNET), true)
        teacher.device(first.name, "blocked") { Block.INTERNET in it.blocks }
        first.close()
        teacher.device(first.name, "gone") { it.connection == Connection.GONE || it.connection == Connection.UNREACHABLE }
        val again = Pupil("01", boot = "2")
        teacher.device(first.name, "locked again") { it.connection == Connection.CONNECTED && it.locked && it.mark == Mark.RESTARTED && Block.INTERNET in it.blocks }
        assertEquals(listOf("locked true", "internet true"), listOf(again.device.next(), again.device.next()))
        eventually("the message") { events.firstOrNull { it is ClassroomEvent.Reapplied } }
        assertTrue(ClassroomEvent.DeviceRestarted(first.name) in events)
        val late = Pupil("02")
        teacher.device(late.name, "locked at once") { it.locked && it.mark == Mark.NEW }
        assertTrue(ClassroomEvent.DeviceAdded(late.name) in events)
        teacher.clearMark(late.name)
        teacher.device(late.name, "no mark") { it.mark == null }
    }

    private fun Classroom.waitUntilAway(name: String) = device(name, "away") { it.connection != Connection.CONNECTED && it.connection != Connection.CONNECTING }

    @Test
    fun `what is lifted while a tablet is away stays lifted`() {
        val pupil = Pupil("01")
        val single = Pupil("02")
        val teacher = teacher(settle = 700)
        teacher.device(pupil.name)
        teacher.device(single.name)
        teacher.setRoom(RoomSwitch.Lock, true)
        teacher.device(pupil.name, "locked") { it.locked }
        teacher.device(single.name, "locked") { it.locked }
        pupil.close()
        single.close()
        teacher.waitUntilAway(pupil.name)
        teacher.waitUntilAway(single.name)
        teacher.setDevice(single.name, RoomSwitch.Lock, false)
        teacher.setRoom(RoomSwitch.Lock, false)
        val back = listOf(Pupil("01", locked = true), Pupil("02", locked = true)) // the same start, locked as before
        for (it in back) {
            teacher.device(it.name, "unlocked") { it.connection == Connection.CONNECTED && it.platform == "android" && !it.locked }
            assertEquals("locked false", it.device.next())
        }
    }

    @Test
    fun `a restriction ended while a tablet is away ends, a colleague's stays`() {
        val maths = Restriction(listOf("org.example.maths"))
        val pupil = Pupil("01")
        val teacher = teacher(settle = 700)
        teacher.device(pupil.name)
        teacher.kiosk(null, maths, 30)
        teacher.device(pupil.name, "restricted") { it.kiosk == maths }
        pupil.close()
        teacher.waitUntilAway(pupil.name)
        teacher.kiosk(null, Restriction.NONE, 30)
        val back = Pupil("01", kiosk = maths)
        assertTrue(back.device.next().startsWith("kiosk [] "))
        teacher.device(pupil.name, "free") { it.connection == Connection.CONNECTED && it.kiosk.isEmpty }
        back.close()
        teacher.waitUntilAway(pupil.name)
        val later = Pupil("01", kiosk = maths)
        teacher.device(pupil.name, "a colleague's") { it.connection == Connection.CONNECTED && it.kiosk == maths }
        Thread.sleep(500)
        assertTrue(later.device.calls.isEmpty())
    }

    @Test
    fun `a tablet that sleeps is shown so, and right again soon after it wakes`() {
        val pupil = Pupil("01")
        val teacher = teacher(settle = 700)
        teacher.device(pupil.name)
        assertTrue(pupil.service.setSign(Sign.QUESTION))
        teacher.device(pupil.name, "question") { it.sign == Sign.QUESTION }
        pupil.service.rest()
        teacher.device(pupil.name, "asleep") { it.connection == Connection.ASLEEP }
        eventually("disconnected") { pupil.service.state.value.takeIf { !it.connected } }
        assertEquals(listOf(pupil.name), teacher.asleep(null, Feature.RESET))
        assertEquals(emptyList<String>(), teacher.reset())
        teacher.setRoom(RoomSwitch.Lock, true)
        // Longer than the first retry: it stays asleep, and nobody gets in.
        val end = System.nanoTime() + 9_000_000_000
        while (System.nanoTime() < end) {
            assertEquals(Connection.ASLEEP, teacher.state.value.devices.single { it.name == pupil.name }.connection)
            Thread.sleep(50)
        }
        assertTrue(pupil.device.calls.isEmpty())
        val begin = System.nanoTime()
        pupil.service.wake()
        assertEquals("locked true", pupil.device.next())
        val took = (System.nanoTime() - begin) / 1_000_000
        println("locked $took ms after waking")
        assertTrue("$took ms", took < 3_000)
        teacher.device(pupil.name, "the question is still there") { it.connection == Connection.CONNECTED && it.locked && it.sign == Sign.QUESTION }
        assertEquals(emptyList<String>(), teacher.asleep(null, Feature.RESET))
    }

    @Test
    fun `lifted by one teacher and locked by another while a tablet is away, it is locked`() {
        for ((round, liftsFirst) in listOf(true, false).withIndex()) {
            val seat = "1$round"
            val pupil = Pupil(seat, locked = true)
            val lifts = teacher(settle = 700)
            val locks = teacher(settle = 700)
            for (it in listOf(lifts, locks)) it.device(pupil.name, "seen") { data -> data.connection == Connection.CONNECTED && data.locked }
            Thread.sleep(800) // both have settled
            pupil.close()
            listOf(lifts, locks).forEach { it.waitUntilAway(pupil.name) }
            lifts.setRoom(RoomSwitch.Lock, false)
            locks.setRoom(RoomSwitch.Lock, true)
            val (early, late) = if (liftsFirst) lifts to locks else locks to lifts
            late.selectRoom("other") // it finds the tablet a moment later
            val back = Pupil(seat, locked = true)
            early.device(pupil.name, "back") { it.connection == Connection.CONNECTED && it.platform == "android" }
            Thread.sleep(500)
            late.selectRoom(room)
            late.device(pupil.name, "back") { it.connection == Connection.CONNECTED && it.platform == "android" }
            Thread.sleep(1500)
            assertTrue("lifting app first: $liftsFirst, ${back.device.calls}", back.service.state.value.locked)
            listOf(lifts, locks).forEach { it.device(pupil.name, "locked") { data -> data.locked } }
            if (liftsFirst) continue
            // By hand and a little later, the last one counts again.
            Thread.sleep(Classroom.INSIST_MILLIS)
            lifts.setRoom(RoomSwitch.Lock, false)
            locks.device(pupil.name, "unlocked by hand") { !it.locked }
            Thread.sleep(1500)
            assertFalse("${back.device.calls}", back.service.state.value.locked)
        }
    }

    @Test
    fun `a class that rests lets go of everybody, and is back at once`() {
        val pupil = Pupil("01")
        val teacher = teacher(settle = 700)
        teacher.device(pupil.name)
        teacher.setRoom(RoomSwitch.Lock, true)
        teacher.device(pupil.name, "locked") { it.locked }
        teacher.show.start(ShowMode.FULLSCREEN)
        eventually("shown") { pupil.service.state.value.showing }
        val view = teacher.openView(pupil.name, ViewMode.WATCH)
        teacher.rest().get()
        assertEquals("its page has to go", RemoteView.Status.CLOSED, view.status.value)
        eventually("alone and without the teacher's screen") { pupil.service.state.value.takeIf { !it.connected && it.showing == null } }
        assertFalse(teacher.show.state.value.active)
        Thread.sleep(Classroom.RETRY_MILLIS + Classroom.ANSWER_MILLIS + 1_000)
        assertFalse("nobody tries again", pupil.service.state.value.connected)
        assertTrue("the lock stays", pupil.service.state.value.locked)
        val begin = System.nanoTime()
        teacher.tryNow()
        teacher.device(pupil.name, "back") { it.connection == Connection.CONNECTED && it.locked }
        assertTrue((System.nanoTime() - begin) / 1_000_000 < 3_000)

        // One that was restarted meanwhile gets its lock back, and a new one is found.
        teacher.rest().get()
        pupil.close()
        Pupil("01", boot = "2")
        val late = Pupil("02")
        teacher.tryNow()
        teacher.device(pupil.name, "locked again") { it.connection == Connection.CONNECTED && it.locked && it.mark == Mark.RESTARTED }
        teacher.device(late.name, "found") { it.connection == Connection.CONNECTED && it.locked }

        repeat(20) { // the screen goes on in the same moment: the last one counts
            teacher.rest()
            teacher.tryNow()
        }
        teacher.rest().get()
        assertTrue(teacher.isResting)
        teacher.device(late.name, "said at once") { it.connection == Connection.UNREACHABLE }
        val again = System.nanoTime()
        teacher.tryNow()
        teacher.device(late.name, "back in the end") { it.connection == Connection.CONNECTED }
        assertTrue("without waiting for the next try", (System.nanoTime() - again) / 1_000_000 < 3_000)
        assertFalse(teacher.isResting)
    }

    @Test
    fun `switched on again while a tablet is away stays on`() {
        val pupil = Pupil("01")
        val teacher = teacher(settle = 700)
        teacher.device(pupil.name)
        teacher.setRoom(RoomSwitch.Lock, true)
        teacher.device(pupil.name, "locked") { it.locked }
        pupil.close()
        teacher.waitUntilAway(pupil.name)
        teacher.setRoom(RoomSwitch.Lock, false)
        teacher.setRoom(RoomSwitch.Lock, true)
        val back = Pupil("01", locked = true)
        teacher.device(pupil.name, "back") { it.connection == Connection.CONNECTED && it.locked }
        Thread.sleep(500)
        assertTrue(back.device.calls.isEmpty())
    }

    @Test
    fun `what another teacher has switched on stays on`() {
        val pupil = Pupil("01")
        val teacher = teacher(settle = 700)
        teacher.device(pupil.name)
        teacher.setRoom(RoomSwitch.Lock, true)
        teacher.device(pupil.name, "locked") { it.locked }
        teacher.setRoom(RoomSwitch.Lock, false)
        teacher.device(pupil.name, "unlocked") { !it.locked }
        pupil.close()
        teacher.waitUntilAway(pupil.name)
        val back = Pupil("01", locked = true) // locked by a colleague meanwhile
        teacher.device(pupil.name, "back") { it.connection == Connection.CONNECTED && it.locked }
        // A teacher app that has just started decides nothing either.
        teacher(settle = 700).device(pupil.name, "seen by the next one") { it.connection == Connection.CONNECTED && it.locked }
        Thread.sleep(500)
        assertTrue(back.device.calls.toString(), back.device.calls.isEmpty())
    }

    @Test
    fun `a new teacher takes over what is switched on`() {
        val pupil = Pupil("01")
        pupil.service.blockChanged(Block.INTERNET, true)
        val teacher = teacher(settle = 1500)
        teacher.device(pupil.name, "blocked") { Block.INTERNET in it.blocks }
        eventually("the switch follows") { teacher.state.value.switches[RoomSwitch.Blocked(Block.INTERNET)]?.takeIf { it.on && it.count == null } }
        teacher.setRoom(RoomSwitch.Blocked(Block.INTERNET), false)
        teacher.device(pupil.name, "free") { it.blocks.isEmpty() }
    }

    @Test
    fun `large view and control`() {
        val pupil = Pupil("01")
        val teacher = teacher()
        teacher.device(pupil.name)
        val screen = Pictures.screen(1920, 1200, 3)
        teacher.openView(pupil.name, ViewMode.CONTROL).use { view ->
            eventually("controlled") { pupil.service.state.value.takeIf { it.controlled } }
            pupil.service.offerFrame(screen)
            assertTrue(Pictures.difference(eventually("a picture") { view.frame.value }, screen) < 3)
            view.pointer(100, 50, setOf(RemoteView.Button.LEFT))
            view.pointer(100, 50)
            view.text("Grüße €😀\n")
            view.scroll(5, 6, 0, 1)
            view.key(0xff1b, true)
            view.key(0xff1b, false)
            assertEquals("Press(x=100, y=50)", pupil.device.next())
            assertEquals("Tap(x=100, y=50)", pupil.device.next())
            assertEquals("Grüße €😀", (1..8).joinToString("") { pupil.device.next().removePrefix("Text(text=").removeSuffix(")") })
            assertEquals(listOf("ENTER", "Scroll(x=5, y=6, dx=0, dy=1)", "BACK"), List(3) { pupil.device.next().replace(Regex("Key\\(key=([A-Z]+).*"), "$1") })
        }
        eventually("the end") { pupil.service.state.value.takeIf { !it.controlled } }
    }

    @Test
    fun `the own screen for the room, also for one that comes later`() {
        val pupils = listOf(Pupil("01"), Pupil("02"), Pupil("03"))
        val teacher = teacher(settle = 700)
        pupils.forEach { teacher.device(it.name) }
        val screen = Pictures.screen(1280, 800, 4)
        teacher.show.start(ShowMode.FULLSCREEN)
        eventually("active") { teacher.show.state.value.takeIf { it.active && it.mode == ShowMode.FULLSCREEN } }
        teacher.show.offerFrame(screen)
        for (pupil in pupils) assertTrue(Pictures.difference(eventually("the picture on ${pupil.name}", 10) { pupil.service.shown.value }.frame, screen) < 3)
        assertEquals("$room-lehrer", pupils[0].service.shown.value!!.teacher)
        val late = Pupil("04")
        eventually("the picture on the late one", 12) { late.service.shown.value }
        eventually("four receivers") { teacher.show.state.value.takeIf { it.receivers == 4 } }
        teacher.device(late.name, "shown") { it.shown == ShowMode.FULLSCREEN }
        teacher.show.stop()
        for (pupil in pupils + late) eventually("the end on ${pupil.name}") { pupil.service.state.value.takeIf { it.showing == null } }
        // The devices hear of it a moment before the own state says so.
        eventually("the own state") { teacher.show.state.value.takeIf { !it.active } }

        teacher.show.start(ShowMode.WINDOW, listOf("$room-01"))
        teacher.show.offerFrame(screen)
        eventually("the window") { pupils[0].service.shown.value }
        assertNull(pupils[1].service.shown.value)
        pupils[0].service.closeShownWindow()
        eventually("nobody looks any more") { teacher.show.state.value.takeIf { !it.active } }
    }

    @Test
    fun `the permission of a certificate ends for the whole room`() {
        val pupil = Pupil("01")
        val key = DeviceKey.generate()
        val line = org.apache.sshd.common.config.keys.PublicKeyEntry.toString(
            org.apache.sshd.certificate.OpenSshCertificateBuilder.userCertificate().publicKey(key.keyPair.public).id("anna")
                .principals(listOf(CERT_PRINCIPAL)).validBefore(Instant.now().plusSeconds(6)).sign(school.keyPair()),
        )
        val teacher = teacher(TeacherPermission.WithCertificate(key, line, school.publicKeyLine()))
        teacher.device(pupil.name)
        eventually("the end", 10) { teacher.state.value.takeIf { it.permissionEnded && it.devices.none { device -> device.connection == Connection.CONNECTED } } }
        eventually("the device knows it") { pupil.service.state.value.takeIf { !it.connected } }
    }

    @Test
    fun `devices that can be switched on have a tile`() {
        val known = listOf(KnownDevice("$room-09", room, "09", listOf("aa:bb:cc:dd:ee:ff")), KnownDevice("other-01", "other", "01", listOf("aa:bb:cc:dd:ee:00")), KnownDevice("../x", room, "1", listOf("aa:bb:cc:dd:ee:00")))
        val teacher = teacher(known = known)
        assertEquals(Connection.GONE, teacher.device("$room-09", "off") { it.canWake }.connection)
        assertEquals(listOf("$room-09"), teacher.wake())
        val packet = Classroom.magicPacket("01:02:03:04:05:06")
        assertEquals(102, packet.size)
        assertEquals(listOf(-1, -1, 1, 2, 3, 4, 5, 6, 1), packet.slice(4..12).map { it.toInt() })
        teacher.selectRoom("other")
        assertEquals(Connection.GONE, teacher.device("other-01", "the other room") { true }.connection)
    }

    private companion object {
        val ROOMS = AtomicInteger((System.nanoTime() / 1000 % 100_000).toInt())
    }
}
