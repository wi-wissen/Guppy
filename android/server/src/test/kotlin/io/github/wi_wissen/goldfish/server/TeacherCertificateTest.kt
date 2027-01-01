// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.server

import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.Classroom
import io.github.wi_wissen.goldfish.classroom.ClassroomDevice
import io.github.wi_wissen.goldfish.classroom.ClassroomSettings
import io.github.wi_wissen.goldfish.classroom.Connection
import io.github.wi_wissen.goldfish.classroom.DeviceKey
import io.github.wi_wissen.goldfish.classroom.Frame
import io.github.wi_wissen.goldfish.classroom.HostCertificate
import io.github.wi_wissen.goldfish.classroom.JpegCodec
import io.github.wi_wissen.goldfish.classroom.PupilConfig
import io.github.wi_wissen.goldfish.classroom.PupilDevice
import io.github.wi_wissen.goldfish.classroom.PupilService
import io.github.wi_wissen.goldfish.classroom.RemoteInput
import io.github.wi_wissen.goldfish.classroom.Restriction
import io.github.wi_wissen.goldfish.classroom.RoomSwitch
import io.github.wi_wissen.goldfish.classroom.TeacherPermission
import io.github.wi_wissen.goldfish.classroom.WebfilterSettings
import io.github.wi_wissen.goldfish.config.ClassroomConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.config.SchoolKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The whole way of a teacher without a fixed teacher tablet: pair, sign in at the original server, take its
 * certificate and control a pupil tablet of :classroom, found over mDNS on the loopback interface.
 */
class TeacherCertificateTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val room = "z${System.nanoTime() % 1_000_000}"

    @Before
    fun original() = SchoolServerProcess.assumeAvailable()

    private class Tablet : PupilDevice {
        val calls = CopyOnWriteArrayList<String>()
        override fun setLocked(on: Boolean) {
            calls += "locked $on"
        }
        override fun setBlock(block: Block, on: Boolean, settings: WebfilterSettings?) = on
        override fun reboot() = Unit
        override fun reset() = Unit
        override fun setKiosk(wanted: Restriction, minutes: Int) = wanted
        override fun notifyReboot(seconds: Int) = Unit
        override fun checkForUpdates() = Unit
        override fun encodeThumbnail(thumbnail: Frame): ByteArray? = null
        override fun input(event: RemoteInput) = Unit
    }

    private object NoPictures : JpegCodec {
        override fun encode(pixels: IntArray, width: Int, height: Int, quality: Int) = ByteArray(0)
        override fun decode(jpeg: ByteArray, width: Int, height: Int): IntArray? = null
    }

    private fun schoolKey(file: File): SchoolKey {
        val quoted = file.readText().replace("\n", "\\n")
        val config = GoldfishConfig.parse(ConfigFile.CLASSROOM, """{"version": 1, "private_key": "$quoted"}""".toByteArray()).getOrNull()
        return (config as ClassroomConfig).privateKey!!
    }

    // The constructors for the loopback interface are internal to :classroom; its tests use them too.
    private fun pupilTablet(config: PupilConfig, device: PupilDevice): PupilService = PupilService::class.java
        .getDeclaredConstructor(PupilConfig::class.java, PupilDevice::class.java, JpegCodec::class.java, Boolean::class.java)
        .newInstance(config, device, NoPictures, true)

    private fun teacherTablet(settings: ClassroomSettings): Classroom = Classroom::class.java
        .getDeclaredConstructor(ClassroomSettings::class.java, JpegCodec::class.java, Boolean::class.java, Long::class.java)
        .newInstance(settings, NoPictures, true, 1500L)

    private fun waitFor(what: String, seconds: Int = 20, found: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (!found()) {
            assertTrue(what, System.nanoTime() < end)
            Thread.sleep(50)
        }
    }

    @Test
    fun theCertificateOpensTabletsOfThisSchoolOnly() {
        val keyFile = SchoolServerProcess.schoolKey(temporary.root)
        val school = schoolKey(keyFile)
        val stranger = schoolKey(SchoolServerProcess.schoolKey(temporary.newFolder()))
        SchoolServerProcess(schoolKey = keyFile).use { server ->
            val sync = ServerSync(DeviceIdentity("abc123", "$room-lehrer")) { emptyList() }
            val pairing = sync.pair(ServerState.EMPTY, sync.inspect(server.address), server.mainPassword.toCharArray()).pairing!!
            val (name, password) = server.person("dora")
            val session = (SchoolAccount(pairing).signIn(name, password) as SignIn.Active).session
            val key = DeviceKey.generate()
            val certificate = session.teacherCertificate(key.publicKeyLine)!!
            val permission = TeacherPermission.WithCertificate(key, certificate.text, school.public.line)
            assertEquals(certificate.validUntil, permission.validUntil)

            val own = Tablet()
            val other = Tablet()
            // The tablet of this school has its certificate from the server and never sees the private key.
            val tablet = ServerSync(DeviceIdentity("def456", "$room-01")) { emptyList() }
            val paired = tablet.pair(ServerState.EMPTY, tablet.inspect(server.address), server.mainPassword.toCharArray())
            val hostKey = DeviceKey.generate()
            val signed = tablet.hostCertificate(paired, hostKey.publicKeyLine, Inventory(room, "01"))
            val strange = DeviceKey.generate()
            pupilTablet(PupilConfig("$room-01", room, "01", school.public, hostKey, signed, "1", port = 0), own).use { first ->
                pupilTablet(PupilConfig("$room-02", room, "02", stranger.public, strange, HostCertificate.sign(stranger, strange, "$room-02"), "1", port = 0), other).use { second ->
                    first.start()
                    second.start()
                    teacherTablet(ClassroomSettings(permission, "$room-lehrer", room)).use { classroom ->
                        classroom.start()
                        fun seen(seat: String): ClassroomDevice? = classroom.state.value.devices.firstOrNull { it.name == "$room-$seat" }
                        waitFor("connected") { seen("01")?.connection == Connection.CONNECTED }
                        waitFor("the other school's tablet is there") { seen("02") != null }
                        classroom.setRoom(RoomSwitch.Lock, true)
                        waitFor("locked") { seen("01")?.locked == true }
                        assertTrue("locked true" in own.calls)
                        waitFor("refused") { seen("02")?.connection == Connection.UNREACHABLE }
                        assertFalse(second.state.value.connected)
                        assertEquals(emptyList<String>(), other.calls)
                    }
                }
            }
        }
    }
}
