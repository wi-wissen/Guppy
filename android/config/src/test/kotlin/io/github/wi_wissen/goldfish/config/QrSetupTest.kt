// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class QrSetupTest {
    private val fixture = JsonParser.parse(
        "sealed.json", File(requireNotNull(System.getProperty("guppy.qr.fixtures")), "sealed.json").readBytes(),
    ) as Node.Obj

    private fun text(key: String) = (fixture.entries.getValue(key) as Node.Str).value

    private fun opened(sealed: String, code: String) = (QrSetup.open(sealed, code) as QrSetup.Result.Opened).setup

    /** Sealed by the web installer. */
    @Test
    fun opensWhatTheWebsiteMade() {
        val setup = opened(text("sealed"), text("code"))
        assertEquals(text("room"), setup.room)
        assertEquals(DeviceRole.TEACHER, setup.role)
        val files = (fixture.entries.getValue("files") as Node.Obj).entries
        assertEquals(files.mapValues { (it.value as Node.Str).value }, setup.files.entries.associate { it.key.fileName to it.value.decodeToString() })
        val config = GoldfishConfig.parsePackage(setup.files + (ConfigFile.DEVICE to setup.deviceFile(" 07 "))).getOrNull()
        assertEquals(DeviceConfig("r204", "07", DeviceRole.TEACHER), config?.device)
        assertFalse("example-secret" in setup.toString())
    }

    @Test
    fun takesTheCodeAsPeopleTypeIt() {
        assertEquals("01170ABC", QrSetup.normalize(" oil7-0a bC"))
        opened(text("sealed"), text("code").lowercase().replace("-", " "))
    }

    @Test
    fun aWrongCodeOpensNothing() {
        val sealed = text("sealed")
        for (code in listOf("", "-", "AAAAA-AAAAA", "ü")) assertEquals(code, QrSetup.Result.WrongCode, QrSetup.open(sealed, code))
        val end = if (sealed.endsWith("AAAA")) "BBBB" else "AAAA"
        assertEquals(QrSetup.Result.WrongCode, QrSetup.open(sealed.dropLast(4) + end, text("code")))
        for (other in listOf("", "1", "2" + sealed.drop(1), "$sealed.x", "1.a.b.c", "1.*.b.c", sealed.replaceFirst(".", ".A"))) {
            assertEquals(other.take(9), QrSetup.Result.Unreadable, QrSetup.open(other, text("code")))
        }
    }

    private fun seal(content: ByteArray): String {
        val packed = ByteArrayOutputStream().also { out ->
            DeflaterOutputStream(out, Deflater(9, true)).use { it.write(content) }
        }.toByteArray()
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec("A".toCharArray(), ByteArray(16), 600_000, 256))
        val data = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.encoded, "AES"), GCMParameterSpec(128, ByteArray(12)))
            updateAAD("guppy-qr-1".toByteArray())
            doFinal(packed)
        }
        return listOf(ByteArray(16), ByteArray(12), data).joinToString(".", "1.") { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
    }

    /** Whoever has the code can seal anything. */
    @Test
    fun theContentIsCheckedToo() {
        val contents = listOf(
            "", "[]", "{}", """{"room":"a","role":"admin","files":{}}""", """{"room":"a","role":"pupil","files":{"device.json":"{}"}}""",
            """{"room":"a","role":"pupil","files":{"../x":"{}"}}""", """{"room":"a","role":"pupil","files":{"admin.json":1}}""",
        ).map { it.toByteArray() } + ByteArray(50 * 1024 * 1024)
        for (content in contents) assertEquals(QrSetup.Result.Unreadable, QrSetup.open(seal(content), "a"))
        val odd = opened(seal("""{"room":"a\",\"x\":\"","role":"pupil","files":{}}""".toByteArray()), "a")
        val problems = GoldfishConfig.parse(ConfigFile.DEVICE, odd.deviceFile("1\"}\ud83d")).problemsOrEmpty
        assertTrue(problems.isNotEmpty() && problems.none { it.code == ProblemCode.UNKNOWN_KEY })
    }
}
