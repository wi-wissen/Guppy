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
        "codes.json", File(requireNotNull(System.getProperty("guppy.qr.fixtures")), "codes.json").readBytes(),
    ) as Node.Obj
    private val codes = (fixture.entries.getValue("codes") as Node.Arr).items.map { it as Node.Obj }

    private fun Node.Obj.text(key: String) = (entries[key] as? Node.Str)?.value

    private fun opened(settings: String, code: String = "") = (QrSetup.open(settings, code) as QrSetup.Result.Opened).setup

    /** Made by the web installer, open and sealed. */
    @Test
    fun opensWhatTheWebsiteMade() {
        assertEquals(7, codes.size)
        for (made in codes) {
            val name = made.text("name")
            val text = made.text("text")!!
            assertEquals(name, made.text("code") != null, QrSetup.isSealed(text))
            val setup = opened(text, made.text("code").orEmpty())
            val content = made.entries.getValue("content") as Node.Obj
            assertEquals(name, content.text("room"), setup.room)
            assertEquals(name, content.text("number"), setup.number)
            assertEquals(name, content.text("role"), setup.role.name.lowercase())
            assertEquals(name, listOf(content.text("admin"), content.text("main")), listOf(setup.admin.passwordHash, setup.admin.mainHash))
            val files = (content.entries.getValue("files") as Node.Obj).entries
            assertEquals(name, files.mapValues { (it.value as Node.Str).value }, setup.files.entries.associate { it.key.fileName to it.value.decodeToString() })
            val config = GoldfishConfig.parsePackage(setup.files + (ConfigFile.DEVICE to setup.deviceFile(" R204", "07 ")), null, setup.admin).getOrNull()
            assertEquals(name, "r204-07", config?.device?.name)
            assertEquals(name, content.text("updates"), config?.device?.updates)
            assertEquals(name, setup.admin, config?.admin)
            assertFalse("pbkdf2" in setup.toString())
        }
    }

    private val sealed = codes.first { it.text("code") != null }
    private val sealedText = sealed.text("text")!!
    private val sealedCode = sealed.text("code")!!

    @Test
    fun takesTheCodeAsPeopleTypeIt() {
        assertEquals("01170ABC", QrSetup.normalize(" oil7-0a bC"))
        opened(sealedText, sealedCode.lowercase().replace("-", " "))
    }

    @Test
    fun aWrongCodeOpensNothing() {
        for (code in listOf("", "-", "AAAAA-AAAAA", "ü")) assertEquals(code, QrSetup.Result.WrongCode, QrSetup.open(sealedText, code))
        val end = if (sealedText.endsWith("AAAA")) "BBBB" else "AAAA"
        assertEquals(QrSetup.Result.WrongCode, QrSetup.open(sealedText.dropLast(4) + end, sealedCode))
        val open = codes.first { it.text("code") == null }.text("text")!!
        val others = listOf(
            "", "0", "1", "0.", "2" + sealedText.drop(1), "$sealedText.x", "1.a.b.c", "1.*.b.c", sealedText.replaceFirst(".", ".A"),
            "0" + sealedText.drop(1), "1" + open.drop(1), "$open.x", "0.*", open.dropLast(40),
        )
        for (other in others) assertEquals(other.take(9), QrSetup.Result.Unreadable, QrSetup.open(other, sealedCode))
    }

    private fun pack(content: ByteArray): ByteArray = ByteArrayOutputStream().also { out ->
        DeflaterOutputStream(out, Deflater(9, true)).use { it.write(content) }
    }.toByteArray()

    private fun seal(content: ByteArray): String {
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec("A".toCharArray(), ByteArray(16), 600_000, 256))
        val data = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.encoded, "AES"), GCMParameterSpec(128, ByteArray(12)))
            updateAAD("guppy-qr-1".toByteArray())
            doFinal(pack(content))
        }
        return listOf(ByteArray(16), ByteArray(12), data).joinToString(".", "1.") { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
    }

    private fun open(content: String) = "0." + Base64.getUrlEncoder().withoutPadding().encodeToString(pack(content.toByteArray()))

    /** Whoever has the code can seal anything, and everybody can make an open one. */
    @Test
    fun theContentIsCheckedToo() {
        fun json(rest: String, role: String = "pupil", admin: String = HASH, main: String = HASH, files: String = "{}") = """{$rest"role":"$role","admin":"$admin","main":"$main","files":$files}"""
        assertEquals(null, opened(open(json(""))).room)
        val contents = listOf(
            "", "[]", "{}", json("", role = "admin"), json("", files = """{"device.json":"{}"}"""), json("", files = """{"admin.json":"{}"}"""),
            json("", files = """{"../x":"{}"}"""), json("", files = """{"network.json":1}"""), """{"role":"pupil","files":{}}""", """{"role":"pupil","admin":"$HASH","files":{}}""",
            json("", main = "secret"),
            json("", admin = "secret"), json("", admin = "\$6\$salt\$hash"), json("", admin = HASH.dropLast(1)), json("", admin = HASH.replace("600000", "99999999")),
            json(""""number":"07","""), json(""""room":"","""), json(""""room":null,"""), json(""""room":"a b","""), json(""""room":"a","number":"","""),
            json(""""room":"${"x".repeat(40)}","number":"${"1".repeat(40)}","""), json(""""room":"a\\",\\"x\\":\\"","number":"1","""),
        )
        for (content in contents) assertEquals(content, QrSetup.Result.Unreadable, QrSetup.open(open(content)))
        for (content in listOf("{}".toByteArray(), ByteArray(50 * 1024 * 1024))) assertEquals(QrSetup.Result.Unreadable, QrSetup.open(seal(content), "a"))
        val problems = GoldfishConfig.parse(ConfigFile.DEVICE, opened(open(json(""))).deviceFile("a\",\"x\":\"", "1\"}\ud83d")).problemsOrEmpty
        assertTrue(problems.isNotEmpty() && problems.none { it.code == ProblemCode.UNKNOWN_KEY })
    }

    /** Over USB the password itself has to come, and a file never brings a hash. */
    @Test
    fun onlyAQrCodeBringsAHash() {
        val device = ConfigFile.DEVICE to """{"version": 1, "room": "a", "number": "1"}""".toByteArray()
        val admin = ConfigFile.ADMIN to """{"version": 1, "password_hash": "$HASH"}""".toByteArray()
        assertEquals(listOf(ProblemCode.MISSING_FILE), GoldfishConfig.parsePackage(mapOf(device)).problemsOrEmpty.map { it.code })
        assertTrue(GoldfishConfig.parsePackage(mapOf(device, admin)).problemsOrEmpty.isNotEmpty())
        assertTrue(GoldfishConfig.parsePackage(mapOf(device), null, AdminConfig.Hashes(HASH, HASH)) is ConfigResult.Ok)
    }

    private companion object {
        const val HASH = "pbkdf2-sha256\$600000\$AAECAwQFBgcICQoLDA0ODw\$3zN80Jumuz8qi/ny7L1HPZ7o+vgUtzil+M7Y92CyGjM"
    }
}
