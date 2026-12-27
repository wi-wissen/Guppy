// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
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
        val found = listOf("EXAMPLE09", " example10 ", "EXAMPLEA1", "EXAMPLE11").map(setup::find)
        assertEquals(listOf(QrSetup.Tablet("r204", "09"), QrSetup.Tablet("r204", "10"), QrSetup.Tablet("r205", "a1"), null), found)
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

    private fun hashes(vararg serials: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(
        serials.map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).copyOf(4) }.reduce(ByteArray::plus),
    )

    private fun withTablets(list: String) = QrSetup.open(seal("""{"room":"r204","role":"pupil","files":{},"tablets":$list}""".toByteArray()), "a")

    @Test
    fun findsATabletByItsSerialNumber() {
        val list = """[["r204","09","${hashes("R52A", "R52B")}"],["r205","99","${hashes("R52C", "R52D")}"],["r205","a9","${hashes("R52E")}"]]"""
        val setup = (withTablets(list) as QrSetup.Result.Opened).setup
        assertTrue(setup.hasTablets)
        val names = listOf("R52A", " r52b ", "R52C", "R52D", "R52E").map { setup.find(it)?.run { "$room-$number" } }
        assertEquals(listOf("r204-09", "r204-10", "r205-99", "r205-100", "r205-a9"), names)
        for (unknown in listOf("R52F", "", " ")) assertEquals(unknown, null, setup.find(unknown))
        val found = setup.find("R52D")!!
        assertEquals("r205-100", (GoldfishConfig.parse(ConfigFile.DEVICE, setup.deviceFile(found.number, found.room)).getOrNull() as DeviceConfig).name)
    }

    @Test
    fun aSerialNumberThatFitsTwiceFindsNothing() {
        val setup = (withTablets("""[["r204","01","${hashes("R52A", "R52B", "R52A")}"]]""") as QrSetup.Result.Opened).setup
        assertEquals("nobody guesses", null, setup.find("R52A"))
        assertEquals("the others are not concerned", "02", setup.find("R52B")?.number)
    }

    @Test
    fun aListOfAnotherFormIsUnreadable() {
        val one = hashes("R52A")
        val large = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(4 * 1001) { it.toByte() })
        val lists = listOf(
            "{}", "1", "[1]", "[[]]", """[["r204","01"]]""", """[["r204","01",1]]""", """[["r204","01",""]]""", """[["r204","01","AAAA"]]""",
            """[["r204","01","*"]]""", """[["R 204","01","$one"]]""", """[["r204","","$one"]]""", """[["r204","a1","${hashes("R52A", "R52B")}"]]""",
            """[["r204","1","$large"]]""",
        )
        for (list in lists) assertEquals(list.take(40), QrSetup.Result.Unreadable, withTablets(list))
        assertFalse((withTablets("[]") as QrSetup.Result.Opened).setup.hasTablets)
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
