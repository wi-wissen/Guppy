// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.ClassroomConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.config.SchoolKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The school's key as a tablet gets it: encrypted by OpenSSH, or as a certificate for the tablet. */
class SchoolKeyTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val school = TestKeys.school()
    private val key = DeviceKey.generate()

    private fun keygen(vararg arguments: String): String = run("ssh-keygen", *arguments)

    private fun run(vararg command: String): String {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val said = process.inputStream.bufferedReader().readText()
        assertEquals(said, 0, process.waitFor())
        return said
    }

    /** As a school server hands it out, with [rounds] of bcrypt. */
    private fun locked(password: String, rounds: Int): ClassroomConfig {
        val file = File(temporary.newFolder(), "key").apply { writeText(school.privateKeyPem) }
        file.setReadable(false, false)
        file.setReadable(true, true)
        // Through a file: Java writes arguments in the encoding of the system, which need not have the umlauts.
        val typed = File(file.parentFile, "password").apply { writeText(password) }
        run("sh", "-c", """ssh-keygen -q -p -P "" -N "$(cat "$1")" -a "$2" -f "$3"""", "sh", typed.path, "$rounds", file.path)
        val text = file.readText().replace("\n", "\\n")
        val json = """{"version": 1, "school_public_key": "${school.public.line}", "locked_key": "$text"}"""
        return GoldfishConfig.parse(ConfigFile.CLASSROOM, json.toByteArray()).getOrNull() as ClassroomConfig
    }

    @Test
    fun `the key locked by OpenSSH opens with its password only`() {
        for ((password, rounds) in listOf("example-Tür \"4\" für alle" to 100, "example-password" to 16, "example-password" to 300)) {
            val config = locked(password, rounds)
            assertNull(config.privateKey)
            val lock = config.lockedKey!!
            assertNull(lock.open("$password "))
            assertNull(lock.open(""))
            val opened = lock.open(password)!!
            assertEquals(school.public, opened.public)
            assertArrayEquals(school.seed, opened.seed)
            // What a tablet stores afterwards.
            val stored = ClassroomConfig(config.publicKey, opened, lock).toBytes()
            val read = GoldfishConfig.parse(ConfigFile.CLASSROOM, stored).getOrNull() as ClassroomConfig
            assertArrayEquals(school.seed, read.privateKey!!.seed)
            assertArrayEquals(school.seed, read.lockedKey!!.open(password)!!.seed)
            assertFalse("PRIVATE" in read.toString() + lock + opened)
        }
    }

    @Test
    fun `OpenSSH reads an opened key`() {
        val opened = locked("example-password", 16).lockedKey!!.open("example-password")!!
        val file = temporary.newFile().apply { writeText(opened.privateKeyPem); setReadable(false, false); setReadable(true, true) }
        assertEquals(school.public.line, keygen("-y", "-f", file.path).trim().split(" ").take(2).joinToString(" "))
    }

    @Test
    fun `a certificate counts for one key, one name and one school`() {
        val certificate = HostCertificate.sign(school, key, "r204-07")
        fun valid(text: String = certificate, of: SchoolKey = school, tablet: DeviceKey = key, name: String = "r204-07") =
            HostCertificate.isValid(text, of.public, tablet, name)
        assertTrue(valid())
        assertFalse("renamed", valid(name = "r204-08"))
        assertFalse("another school", valid(of = TestKeys.school()))
        assertFalse("another tablet", valid(tablet = DeviceKey.generate()))
        assertFalse(valid(text = ""))
        assertFalse(valid(text = certificate.replace("AAAA", "AAAB")))
        assertThrows(IllegalArgumentException::class.java) {
            PupilConfig("r204-08", "r204", "08", school.public, key, certificate, "1", port = 0)
        }
    }

    @Test
    fun `a certificate made by OpenSSH counts, unless it ends or is for more`() {
        val folder = temporary.newFolder()
        val ca = File(folder, "ca").apply { writeText(school.privateKeyPem); setReadable(false, false); setReadable(true, true) }
        val subject = File(folder, "host.pub").apply { writeText(key.publicKeyLine + "\n") }
        fun made(vararg options: String): Boolean {
            keygen("-q", "-s", ca.path, "-I", "r204-07", *options, subject.path)
            val text = File(folder, "host-cert.pub").readText().split(" ").take(2).joinToString(" ")
            return HostCertificate.isValid(text, school.public, key, "r204-07")
        }
        assertTrue(made("-h", "-n", "r204-07"))
        assertFalse(made("-h", "-n", "r204-07,r204-08"))
        assertFalse(made("-h", "-n", "r204-07", "-V", "+1d"))
        assertFalse("for a person", made("-n", "r204-07"))
    }
}
