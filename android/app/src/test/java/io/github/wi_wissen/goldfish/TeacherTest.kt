package io.github.wi_wissen.goldfish

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.capture.CapturePermissionActivity
import io.github.wi_wissen.goldfish.capture.Handover
import io.github.wi_wissen.goldfish.capture.ScreenCapture
import io.github.wi_wissen.goldfish.capture.handedOver
import io.github.wi_wissen.goldfish.classroom.Frame
import io.github.wi_wissen.goldfish.classroom.TeacherController
import io.github.wi_wissen.goldfish.config.ClassroomConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.store.AdminAuth
import io.github.wi_wissen.goldfish.store.AdminRight
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class)
class TeacherTest {
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private val graph = app.graph
    private val key = File("../../shared/config-fixtures/valid/classroom-test-only-key.json").readText()

    private fun pupilTablet(paired: Boolean) {
        graph.state.finished = true
        graph.config.fill(ConfigFile.DEVICE to TEACHER_JSON.replace("teacher", "pupil"), ConfigFile.CLASSROOM to key)
        if (paired) {
            val state = """{"version": 1, "address": "10.0.0.2", "fingerprint": "${"ab".repeat(32)}", "name": "server", "token": "example-token"}"""
            graph.config.putSecret("server-state", state.toByteArray())
        }
    }

    @Test
    fun `without a teacher's rights the classroom is only a way to the sign-in`() {
        pupilTablet(paired = true)
        assertTrue(graph.teacher.isOffered)
        assertFalse(graph.teacher.isAvailable)
        val page = Robolectric.buildActivity(TeacherActivity::class.java).setup()
        assertFalse(page.get().isFinishing)
        assertNull("nothing of the room, and no connection", graph.teacher.classroom.value)

        graph.kiosk.setScreenLocked(true)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("not above the lock page", page.get().isFinishing)
        page.pause().stop().destroy()
        val second = Robolectric.buildActivity(TeacherActivity::class.java).setup()
        assertTrue("nor from behind it", second.get().isFinishing)
    }

    @Test
    fun `without a school server nobody is sent to a sign-in that leads nowhere`() {
        pupilTablet(paired = false)
        assertFalse(graph.teacher.isOffered)
        assertTrue(Robolectric.buildActivity(TeacherActivity::class.java).setup().get().isFinishing)
        assertNull(graph.teacher.classroom.value)
    }

    /** The key in this file is locked with "example-admin-password". */
    @Test
    fun `a teacher tablet opens the key of the school server once with the admin password`() {
        graph.state.finished = true
        graph.config.fill(ConfigFile.DEVICE to TEACHER_JSON, ConfigFile.CLASSROOM to File("../../shared/config-fixtures/valid/classroom-shared-test-only-key.json").readText())
        assertFalse("without a screen lock nobody gets in", graph.teacher.isOffered)
        app.device.isScreenLockSet = true
        assertTrue(graph.teacher.isLocked && graph.teacher.isOffered)
        assertFalse(graph.teacher.isAvailable)
        val page = Robolectric.buildActivity(TeacherActivity::class.java).setup()
        assertFalse("it asks for the password", page.get().isFinishing)
        assertNull(graph.teacher.classroom.value)

        assertEquals(AdminAuth.Result.Wrong, graph.teacher.unlock("example-main-password"))
        assertTrue(graph.teacher.isLocked)
        assertEquals("it counts with the device setup", 1, graph.state.failedLogins)
        assertEquals(AdminAuth.Result.Ok(AdminRight.ADMIN), graph.teacher.unlock("example-admin-password"))
        assertFalse(graph.teacher.isLocked)
        assertTrue("from now on without a question", graph.teacher.isAvailable)
        assertNotNull((graph.config.model(ConfigFile.CLASSROOM) as ClassroomConfig).lockedKey)
        page.pause().stop().destroy()

        graph.config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.CLASSROOM to File("../../shared/config-fixtures/valid/classroom-shared-test-only-key.json").readText())
        assertFalse(graph.teacher.isLocked)
        assertEquals("a pupil tablet never opens it", AdminAuth.Result.Wrong, graph.teacher.unlock("example-admin-password"))
    }

    @Test
    fun `the page of the classroom ends with the permission`() {
        graph.state.finished = true
        graph.config.fill(ConfigFile.DEVICE to TEACHER_JSON, ConfigFile.CLASSROOM to key)
        app.device.isScreenLockSet = true
        val page = Robolectric.buildActivity(TeacherActivity::class.java).setup()
        val first = graph.teacher.classroom.value
        assertNotNull(first)
        assertFalse(page.get().isFinishing)

        graph.teacher.end() // signed out, reset, midnight
        val next = graph.teacher.open() // the next teacher is quicker than the page
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("nobody finds the room of the teacher before", page.get().isFinishing)
        page.pause().stop().destroy()
        assertNotSame(first, next)
        assertEquals("the page before does not end the room of the next", next, graph.teacher.classroom.value)
        graph.teacher.end()
    }

    @Suppress("DEPRECATION") // the way Android itself leaves the state of the battery behind
    private fun power(screenOn: Boolean, plugged: Boolean, action: String) {
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).turnScreenOn(screenOn)
        app.sendStickyBroadcast(android.content.Intent(android.content.Intent.ACTION_BATTERY_CHANGED).putExtra(android.os.BatteryManager.EXTRA_PLUGGED, if (plugged) 1 else 0))
        app.sendBroadcast(android.content.Intent(action))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `an open class ends some time after the screen has gone off, on battery only`() {
        val teacher = graph.teacher
        graph.state.finished = true
        graph.config.fill(ConfigFile.DEVICE to TEACHER_JSON, ConfigFile.CLASSROOM to key)
        app.device.isScreenLockSet = true
        power(screenOn = true, plugged = true, android.content.Intent.ACTION_SCREEN_ON)
        val classroom = checkNotNull(teacher.open())
        val alarms = shadowOf(app.getSystemService(android.app.AlarmManager::class.java))
        fun planned() = alarms.scheduledAlarms.count { shadowOf(it.operation).savedIntent.action == TeacherController.REST }
        fun until(what: String, condition: () -> Boolean) {
            val end = System.nanoTime() + 10_000_000_000
            while (!condition()) { assertTrue(what, System.nanoTime() < end); Thread.sleep(20) }
        }
        power(screenOn = false, plugged = true, android.content.Intent.ACTION_SCREEN_OFF)
        assertEquals("on the charger it goes on", 0, planned())
        power(screenOn = false, plugged = false, android.content.Intent.ACTION_POWER_DISCONNECTED)
        assertEquals(1, planned())
        power(screenOn = true, plugged = false, android.content.Intent.ACTION_SCREEN_ON)
        assertEquals("somebody is back in time", 0, planned())
        power(screenOn = false, plugged = false, android.content.Intent.ACTION_SCREEN_OFF)
        assertEquals(1, planned())
        assertFalse(classroom.isResting)
        app.sendBroadcast(android.content.Intent(TeacherController.REST).setPackage(app.packageName))
        shadowOf(Looper.getMainLooper()).idle()
        until("it rests") { classroom.isResting }
        assertTrue("the class is still there", teacher.classroom.value === classroom)
        power(screenOn = true, plugged = false, android.content.Intent.ACTION_SCREEN_ON)
        until("and is back with the screen") { !classroom.isResting }
        teacher.end()
        assertEquals(0, planned())
    }

    @Test
    fun `a colleague who stops watching does not end the show`() {
        val capture = ScreenCapture(app) { true }
        val frame = Frame(IntArray(1), 1, 1)
        val got = mutableListOf<String>()
        capture.use("show", 200) { got += "show" }
        capture.use("feed", 60_000) { got += "feed" }
        assertEquals("as often as the one in a hurry needs it", 200, capture.minimumMs)
        capture.deliver(frame)
        Thread.sleep(250)
        capture.deliver(frame)
        assertEquals(listOf("feed", "show", "show"), got.sorted())
        capture.release("feed")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2))
        assertEquals("nothing after it has gone", 1, got.count { it == "feed" })
        assertNull("still recording", shadowOf(app).nextStoppedService)
        capture.repeat("show")
        assertEquals(3, got.count { it == "show" })
        capture.release("show")
        assertNotNull(shadowOf(app).nextStoppedService)
    }

    @Test
    fun `the last change before the screen comes to rest arrives`() {
        val capture = ScreenCapture(app) { true }
        val frames = List(3) { Frame(IntArray(1), 1, 1) }
        val got = mutableListOf<Frame>()
        capture.use("show", 200) { got += it }
        frames.forEach(capture::deliver) // faster than it wants them, as after a slow copy
        assertEquals(listOf(frames[0]), got)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertEquals("the newest, once", listOf(frames[0], frames[2]), got)
    }

    @Test
    fun `no pupil is asked whether the screen may be recorded`() = runBlocking {
        val capture = ScreenCapture(app) { false }
        assertFalse(capture.start())
        assertFalse("nor in the device test", capture.probe())
        assertNull(shadowOf(app).nextStartedActivity)
        val asking = launch(start = CoroutineStart.UNDISPATCHED) { capture.start(mayAsk = true) }
        assertEquals("a teacher who shows the screen is", CapturePermissionActivity::class.java.name, shadowOf(app).nextStartedActivity?.component?.className)
        asking.cancel()
    }

    @Test
    fun `an app that opens in the same moment does not keep the recording from starting`() = runBlocking {
        val capture = ScreenCapture(app) { true }
        val started = async(Dispatchers.Default) { capture.start() }
        val pages = mutableListOf<String?>()
        withTimeout(20_000) {
            while (pages.size < 2) { // nobody answers the first one
                shadowOf(app).nextStartedActivity?.let { pages += it.component?.className }
                delay(20)
            }
        }
        capture.onRefused() // an app covers the page: that is no answer to somebody who has the right
        withTimeout(10_000) {
            while (pages.size < 3) {
                shadowOf(app).nextStartedActivity?.let { pages += it.component?.className }
                delay(20)
            }
        }
        assertEquals(List(3) { CapturePermissionActivity::class.java.name }, pages)
        assertTrue(capture.isAsking)
        capture.onStarted()
        assertTrue(started.await())
        assertFalse("a page that comes to life later asks nobody", capture.isAsking)
    }

    @Test
    fun `a picture is handed over once and then forgotten`() = runBlocking {
        var handover: Handover<String>? = null
        val got = async(start = CoroutineStart.UNDISPATCHED) { suspendCancellableCoroutine { handover = Handover(it) } }
        val kept = checkNotNull(handover)
        kept.give("picture")
        kept.give("late")
        assertEquals("picture", got.await())
        assertTrue("Android may keep the callback for long", kept.isEmpty)

        val left = async(start = CoroutineStart.UNDISPATCHED) { suspendCancellableCoroutine { handover = Handover(it) } }
        left.cancelAndJoin()
        assertTrue(checkNotNull(handover).isEmpty)
    }

    @Test
    fun `a picture that Android never hands over holds nobody up`() = runBlocking {
        var kept: Handover<String?>? = null
        assertNull(withTimeout(5_000) { handedOver<String>(50) { kept = it } })
        checkNotNull(kept).give("late")
        assertEquals("picture", handedOver<String>(5_000) { it.give("picture") })
    }

    @Test
    fun `disconnecting from the school server lasts, and nothing of it is left on a tablet given back`() = runBlocking {
        graph.state.finished = true
        graph.config.fill(
            ConfigFile.DEVICE to DEVICE_JSON,
            ConfigFile.SERVER to File("../../shared/config-fixtures/valid").listFiles()!!.first { it.name.startsWith("server") }.readText(),
        )
        assertTrue(graph.server.isUsed)
        graph.server.unpair()
        assertFalse("otherwise the next start would pair again", graph.server.isUsed)

        File(app.filesDir, "setup-qr").mkdirs()
        File(app.filesDir, "setup-qr/admin.json.sealed").writeText("left over")
        graph.removeManagement()
        assertFalse(File(app.filesDir, "setup-qr").exists())
        assertFalse(File(app.filesDir, "config").exists())
        assertNull(graph.server.pairing)
    }
}
