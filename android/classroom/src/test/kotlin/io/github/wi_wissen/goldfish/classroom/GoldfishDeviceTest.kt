// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.time.Instant

/**
 * Our teacher side against a pupil device of Goldfish OS: goldfish-classroomd behind OpenSSH's sshd, announced by
 * Avahi. src/test/goldfish/device.sh runs it (as root); GUPPY_GOLDFISH_KEY is the file with its school key.
 */
class GoldfishDeviceTest {
    @get:Rule
    val limit: Timeout = Timeout.seconds(40)

    private val key = System.getenv("GUPPY_GOLDFISH_KEY").orEmpty()

    @Before
    fun need() = Goldfish.need(key.isNotEmpty() && File(key).canRead(), "GUPPY_GOLDFISH_KEY of a running device.sh")

    private val school by lazy { TestKeys.school(File(key).readText()) }

    private fun room(permission: TeacherPermission, block: (Classroom) -> Unit) =
        Classroom(ClassroomSettings(permission, "r900-lehrer", "r900"), Pictures, true, 1500).use { it.start(); block(it) }

    private fun Classroom.device(what: String, fits: (ClassroomDevice) -> Boolean) =
        eventually(what, 12) { state.value.devices.firstOrNull { it.name == "r900-07" && fits(it) } }

    @Test
    fun `lock, blocks and the screen on a Goldfish device`() = room(TeacherPermission.WithSchoolKey(school)) { teacher ->
        val device = teacher.device("connected") { it.connection == Connection.CONNECTED && it.picture != PictureState.STARTING }
        assertEquals(listOf("r900", "07", "goldfish"), listOf(device.room, device.seat, device.platform))
        assertTrue(Feature.POWEROFF in device.features && Feature.CONTROL in device.features)
        assertTrue(Feature.RESET !in device.features && Feature.KIOSK !in device.features)
        teacher.setRoom(RoomSwitch.Lock, true)
        teacher.device("locked") { it.locked }
        teacher.setRoom(RoomSwitch.Lock, false)
        teacher.device("unlocked") { !it.locked }
        teacher.setRoom(RoomSwitch.Blocked(Block.DRIVES), true)
        teacher.device("drives locked") { Block.DRIVES in it.blocks }
        teacher.setRoom(RoomSwitch.Blocked(Block.DRIVES), false)
        teacher.device("drives free") { it.blocks.isEmpty() }
        assertEquals(emptyList<String>(), teacher.reset())
        // The device says that it shows; without a desktop there it has no viewer and closes the connection.
        teacher.show.start(ShowMode.FULLSCREEN)
        teacher.device("shows") { it.shown == ShowMode.FULLSCREEN }
        teacher.show.stop()
        teacher.device("shows no more") { it.shown == null }
    }

    @Test
    fun `a certificate as the school server makes it, and one it does not take`() {
        val folder = Goldfish.folder()
        val teacherKey = DeviceKey.generate()
        fun sign(principal: String, name: String): String {
            File(folder, "$name.pub").writeText(teacherKey.publicKeyLine + "\n")
            val command = listOf("ssh-keygen", "-q", "-s", key, "-I", "anna.k", "-n", principal, "-O", "clear", "-V", "-5m:+1h", "$folder/$name.pub")
            assertEquals(0, ProcessBuilder(command).inheritIO().start().waitFor())
            return File(folder, "$name-cert.pub").readText().trim()
        }
        val permission = TeacherPermission.WithCertificate(teacherKey, sign("goldfish-classroom", "a"), school.publicKeyLine())
        assertTrue(permission.validUntil in Instant.now().plusSeconds(3400)..Instant.now().plusSeconds(3700))
        room(permission) { it.device("connected") { device -> device.connection == Connection.CONNECTED } }
        assertThrows(IllegalArgumentException::class.java) { TeacherPermission.WithCertificate(teacherKey, sign("goldfish-power", "b"), school.publicKeyLine()) }
    }

    @Test
    fun `another school's key does not get in, and the device must be who it says`() {
        val here = InetAddress.getByName("127.0.0.1")
        TeacherSsh(TeacherPermission.WithSchoolKey(TestKeys.school())).use { ssh ->
            assertThrows(IOException::class.java) { ssh.connect("r900-07", here, 47100, null) }
        }
        TeacherSsh(TeacherPermission.WithSchoolKey(school)).use { ssh ->
            assertThrows(IOException::class.java) { ssh.connect("r900-08", here, 47100, null) }
            ssh.connect("r900-07", here, 47100, null).close()
        }
    }
}
