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
import io.github.wi_wissen.goldfish.classroom.DeviceKey
import io.github.wi_wissen.goldfish.classroom.HostCertificate
import io.github.wi_wissen.goldfish.classroom.PupilService
import io.github.wi_wissen.goldfish.classroom.PupilState
import io.github.wi_wissen.goldfish.classroom.Sign
import io.github.wi_wissen.goldfish.config.ClassroomConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.reset.ResetState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    private fun school() = graph.config.model(ConfigFile.CLASSROOM) as ClassroomConfig

    @Test
    fun `without a school server the tablet signs once and forgets the private key`() {
        setUp(DEVICE_JSON)
        val key = school().privateKey!!
        graph.pupil.refresh()
        assertNull("the private key is gone", school().privateKey)
        assertFalse("PRIVATE" in graph.config.raw(ConfigFile.CLASSROOM)!!.decodeToString())
        val proof = graph.certificate.current()!!
        assertEquals(key.public, proof.school)
        until("the service starts") { graph.pupil.service.value != null }

        // Another name: no certificate, no classroom, until the file comes once more.
        assertTrue(graph.editor.setDevice("r204", "08", teacher = false).isEmpty())
        graph.pupil.refresh()
        assertNull(graph.certificate.current())
        until("the service ends") { graph.pupil.service.value == null }
        assertFalse("a certificate for the old name", graph.certificate.keep(proof.certificate))
        val other = """{"version": 1, "private_key": "x"}"""
        assertTrue(graph.editor.setSchoolKey(other.toByteArray()).isNotEmpty())
        assertTrue(graph.editor.setSchoolKey(this.key.toByteArray()).isEmpty())
        graph.pupil.refresh()
        assertNull(school().privateKey)
        until("the service is back") { graph.pupil.service.value != null }

        // The same tablet back under its old name: that certificate was replaced.
        assertTrue(graph.editor.setDevice("r204", "07", teacher = false).isEmpty())
        graph.pupil.refresh()
        assertNull(graph.certificate.current())
    }

    @Test
    fun `with a school server the tablet needs only the certificate`() {
        val signer = school(key).privateKey!!
        graph.state.finished = true
        graph.config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.CLASSROOM to ClassroomConfig(signer.public).toBytes().decodeToString())
        graph.pupil.refresh()
        assertNull("nothing to prove its name with", graph.pupil.service.value)
        assertNull(graph.certificate.current())
        for ((what, wrong) in mapOf(
            "another name" to HostCertificate.sign(signer, graph.config.deviceKey(), "r204-08"),
            "another tablet" to HostCertificate.sign(signer, DeviceKey.generate(), "r204-07"),
            "nothing" to "",
        )) assertFalse(what, graph.certificate.keep(wrong))
        assertTrue(graph.certificate.keep(HostCertificate.sign(signer, graph.config.deviceKey(), "r204-07")))
        graph.pupil.refresh()
        until("the service starts") { graph.pupil.service.value != null }
        val first = graph.pupil.service.value

        // The school has made a new key: the old certificate counts no more.
        graph.config.put(ConfigFile.CLASSROOM, OTHER_SCHOOL.toByteArray())
        graph.pupil.refresh()
        assertNull(graph.certificate.current())
        until("nobody of the old school gets in") { graph.pupil.service.value !== first }
    }

    @Test
    fun `a teacher tablet keeps the usable key, as a pupil tablet it gives it away`() {
        setUp(TEACHER_JSON)
        graph.pupil.refresh()
        assertNotNull(school().privateKey)
        assertNull(graph.certificate.current())
        assertTrue(graph.editor.setDevice("r204", "00", teacher = false).isEmpty())
        graph.pupil.refresh()
        assertNull(school().privateKey)
        assertNotNull(graph.certificate.current())
    }

    private fun school(text: String) = GoldfishConfig.parse(ConfigFile.CLASSROOM, text.toByteArray()).getOrNull() as ClassroomConfig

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

    private companion object {
        const val OTHER_SCHOOL = """{"version": 1, "school_public_key": "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIAABAgMEBQYHCAkKCwwNDg8QERITFBUWFxgZGhscHR4f"}"""
    }
}
