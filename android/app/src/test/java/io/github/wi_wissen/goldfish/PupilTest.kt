package io.github.wi_wissen.goldfish

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInfo
import android.os.BatteryManager
import android.os.Looper
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.classroom.Restriction
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.CaptureDemand
import io.github.wi_wissen.goldfish.classroom.ClassroomOverlay
import io.github.wi_wissen.goldfish.classroom.PupilService
import io.github.wi_wissen.goldfish.classroom.PupilState
import io.github.wi_wissen.goldfish.classroom.Sign
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.reset.ResetState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowPowerManager
import java.io.File

/** The classroom as the parts of the app work together, with the real service of :classroom. */
@RunWith(AndroidJUnit4::class)
class PupilTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val device = FakeDevice()
    private val graph = AppGraph(app, device, testBox(), classroomPort = 0)
    private val key = File("../../shared/config-fixtures/valid/classroom-test-only-key.json").readText()

    @Before fun log() { ShadowLog.stream = System.out }

    @After
    fun stop() {
        graph.pupil.stop()
        runBlocking { graph.pupil.ending?.join() } // the next test needs the port
    }

    private fun setUp(deviceFile: String) {
        graph.state.finished = true
        graph.config.fill(ConfigFile.DEVICE to deviceFile, ConfigFile.CLASSROOM to key)
    }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!condition()) {
            assertTrue(what, System.nanoTime() < end)
            Thread.sleep(20)
        }
    }

    @Test
    fun `a lock and a kiosk outlive a reset and a new service`() {
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = "org.example.app" })
        setUp(DEVICE_JSON)
        graph.pupil.refresh()
        until("the service starts") { graph.pupil.service.value != null }
        val first = graph.pupil.service.value!!
        graph.kiosk.startTemporary(listOf("org.example.app"), 5)
        graph.setScreenLocked(true)
        until("the teacher sees both") { first.state.value.locked && first.state.value.kiosk.packages == listOf("org.example.app") }

        graph.reset.start()
        until("the reset has prepared the tablet") { (graph.reset.status.value as? ResetState.Running)?.step != null }
        assertTrue(graph.kiosk.screen.value.screenLocked)
        assertEquals(setOf("org.example.app"), graph.kiosk.screen.value.kiosk)

        setUp(DEVICE_JSON.replace("07", "08"))
        graph.pupil.refresh()
        until("a new service") { graph.pupil.service.value.let { it != null && it !== first } }
        val second = graph.pupil.service.value!!.state.value
        assertTrue(second.locked)
        assertEquals(listOf("org.example.app"), second.kiosk.packages)

        graph.setScreenLocked(false)
        graph.kiosk.endTemporary()
        until("lifted") { graph.pupil.service.value!!.state.value.let { !it.locked && it.kiosk.isEmpty } }
    }

    @Suppress("DEPRECATION") // the way Android itself leaves the state of the battery behind
    private fun power(screenOn: Boolean, plugged: Boolean, action: String) {
        shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(screenOn)
        app.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_PLUGGED, if (plugged) BatteryManager.BATTERY_PLUGGED_USB else 0))
        app.sendBroadcast(Intent(action))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun isResting(): Boolean = PupilService::class.java.getDeclaredField("resting").run {
        isAccessible = true
        getBoolean(graph.pupil.service.value)
    }

    @Test
    fun `sleeps with a dark screen off the charger only, and what a teacher has set stays`() {
        power(screenOn = true, plugged = true, Intent.ACTION_SCREEN_ON)
        setUp(DEVICE_JSON)
        graph.pupil.refresh()
        until("the service starts") { graph.pupil.service.value != null }
        val service = graph.pupil.service.value
        graph.setScreenLocked(true)
        assertTrue(graph.blocks.set(Block.STORAGE, true, null))
        power(screenOn = false, plugged = true, Intent.ACTION_SCREEN_OFF)
        Thread.sleep(500)
        assertFalse("on the charger it stays", isResting())
        power(screenOn = false, plugged = false, Intent.ACTION_POWER_DISCONNECTED)
        until("asleep") { isResting() }
        until("the goodbye is over") { ShadowPowerManager.getLatestWakeLock()?.isHeld == false }
        assertTrue(graph.kiosk.screen.value.screenLocked)
        assertEquals(setOf(Block.STORAGE), graph.blocks.active.value)
        power(screenOn = true, plugged = false, Intent.ACTION_SCREEN_ON)
        until("awake") { !isResting() }
        assertTrue("the same service", graph.pupil.service.value === service)
        assertTrue(service!!.state.value.locked)
        assertEquals(setOf(Block.STORAGE), service.state.value.blocks)
        power(screenOn = false, plugged = false, Intent.ACTION_SCREEN_OFF)
        until("asleep again") { isResting() }
        power(screenOn = false, plugged = true, Intent.ACTION_POWER_CONNECTED)
        until("the charger wakes it") { !isResting() }
    }

    @Test
    fun `without a classroom nothing of the teacher stays`() {
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = "org.example.app" })
        setUp(DEVICE_JSON)
        graph.pupil.refresh()
        until("the service starts") { graph.pupil.service.value != null }
        graph.setScreenLocked(true)
        graph.setShowing(true)
        graph.kiosk.startTemporary(listOf("org.example.app"), 5)
        assertTrue(graph.blocks.set(Block.STORAGE, true, null))

        setUp(TEACHER_JSON)
        graph.pupil.refresh()
        runBlocking { graph.pupil.ending?.join() }
        val rule = graph.kiosk.screen.value
        assertFalse(rule.screenLocked)
        assertFalse(rule.showing)
        assertNull(rule.kioskUntil)
        assertTrue(graph.blocks.active.value.isEmpty())
    }

    @Test
    fun `the device setup is private, also for a new service and with two pages`() {
        setUp(DEVICE_JSON)
        graph.pupil.setPrivate(true)
        graph.pupil.setPrivate(true)
        graph.pupil.setPrivate(false)
        graph.pupil.refresh()
        until("the service starts") { graph.pupil.service.value != null }
        assertTrue(isPrivate())
        graph.pupil.setPrivate(false)
        assertFalse(isPrivate())
    }

    private fun isPrivate(): Boolean = PupilService::class.java.getDeclaredField("secluded").run {
        isAccessible = true
        getBoolean(graph.pupil.service.value)
    }

    @Test
    fun `nobody is watched without the note`() {
        fun state(connected: Boolean, viewed: Boolean, sign: Sign? = null) = PupilState(
            connected = connected, viewed = viewed, controlled = false, locked = false, blocks = emptySet(), kiosk = Restriction.NONE,
            showing = null, sign = sign, capture = CaptureDemand.NONE,
        )
        assertFalse(ClassroomOverlay.showsNote(null, recording = false))
        assertFalse(ClassroomOverlay.showsNote(state(connected = true, viewed = false), recording = false))
        assertFalse("a raised sign is in the card", ClassroomOverlay.showsNote(state(connected = true, viewed = false, sign = Sign.QUESTION), recording = false))
        assertTrue("a large view alone", ClassroomOverlay.showsNote(state(connected = false, viewed = true), recording = false))
        assertTrue("until the recording has ended", ClassroomOverlay.showsNote(state(connected = false, viewed = false), recording = true))
    }

    @Test
    fun `a teacher tablet without a screen lock leads no classroom`() {
        setUp(TEACHER_JSON)
        assertFalse(graph.teacher.isAvailable)
        assertNull(graph.teacher.open())
        device.isScreenLockSet = true
        assertTrue(graph.teacher.isAvailable)
    }
}
