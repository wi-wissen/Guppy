package io.github.wi_wissen.goldfish

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.setup.SetupFinisher
import io.github.wi_wissen.goldfish.setup.SetupRights
import io.github.wi_wissen.goldfish.setup.SetupStore
import io.github.wi_wissen.goldfish.setup.qr.QrSetupFlow
import io.github.wi_wissen.goldfish.setup.qr.QrState
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.LocalState
import io.github.wi_wissen.goldfish.store.PasswordHash
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.Deflater
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@RunWith(AndroidJUnit4::class)
class QrSetupTest {
    @get:Rule val folder = TemporaryFolder()
    private val state = LocalState(ApplicationProvider.getApplicationContext<Context>())
    private val staged by lazy { SetupStore(folder.root.resolve("setup-qr"), testBox()) }
    private val config by lazy { ConfigStore(folder.root.resolve("config"), testBox()) }
    private var allFiles = true
    private var helps = true
    private val asked = mutableListOf<String>()
    private val tablet = object : QrSetupFlow.Tablet {
        override fun grantOwnRights() { asked += "rights" }
        override val hasAllFiles get() = allFiles
        override val helps get() = this@QrSetupTest.helps
        override fun serialNumber(): String? { asked += "serial"; return serial }
    }
    private var serial: String? = "R52B"
    private var owner = true
    private var accepted = 0

    private fun flow(sealed: String) = QrSetupFlow(
        sealed, staged,
        SetupFinisher(staged, config, state, { SetupRights(owner, true, allFiles, true) }, { PasswordHash.create(it, 1000) }),
        tablet,
    ) { accepted++ }

    private val website = JSONObject(File("../../shared/qr-fixtures/sealed.json").readText())

    /** As the website seals it. */
    private fun seal(files: Map<String, String>, room: String = "r204", role: String = "pupil", tablets: JSONArray? = null): String {
        val json = JSONObject().put("room", room).put("role", role).put("files", JSONObject(files)).putOpt("tablets", tablets).toString().toByteArray()
        val deflater = Deflater(9, true).apply { setInput(json); finish() }
        val packed = ByteArray(json.size + 100).let { it.copyOf(deflater.deflate(it)) }
        val (salt, iv) = listOf(16, 12).map { ByteArray(it).also(SecureRandom()::nextBytes) }
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(CODE.replace("-", "").toCharArray(), salt, 600_000, 256)).encoded
        val data = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD("guppy-qr-1".toByteArray())
            doFinal(packed)
        }
        return "1." + listOf(salt, iv, data).joinToString(".") { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
    }

    private fun QrSetupFlow.message() = (state.value as QrState.Code).message

    @Test
    fun `takes over what the website has sealed`() = runBlocking {
        val flow = flow(website.getString("sealed"))
        flow.enter(website.getString("code").lowercase().replace("-", " "), " 07 ")
        assertEquals("nothing is accepted before somebody has seen the name", QrState.Name("r204-07"), flow.state.value)
        assertEquals(0, accepted)
        flow.confirm()
        assertEquals(QrState.Done, flow.state.value)
        assertEquals(1, accepted)
        assertTrue(state.finished && state.policiesPending)
        assertEquals("r204-07", config.settings()!!.device.name)
        assertEquals("Schule", config.settings()!!.network!!.wifi!!.ssid)
        assertTrue(PasswordHash.verify("example-secret", config.passwordHash()!!))
        assertFalse("nothing staged is left", staged.hasFiles())
    }

    @Test
    fun `waits for the access to all files`() = runBlocking {
        allFiles = false
        val flow = flow(seal(mapOf("admin.json" to ADMIN_JSON)))
        flow.enter(CODE, "07")
        flow.returned()
        assertEquals(QrState.Name("r204-07"), flow.state.value)
        flow.confirm()
        assertEquals(QrState.Files("r204-07"), flow.state.value)
        flow.returned()
        assertEquals("still without it", QrState.Files("r204-07"), flow.state.value)
        assertFalse(state.finished)
        assertNull(config.settings())
        allFiles = true
        flow.returned()
        assertEquals(QrState.Done, flow.state.value)
        assertTrue(state.finished && state.resetsAtBoot)
        assertEquals(1, accepted)
    }

    @Test
    fun `asks for the switch of the remote control, last`() = runBlocking {
        allFiles = false
        helps = false
        val flow = flow(seal(mapOf("admin.json" to ADMIN_JSON)))
        assertEquals("nothing before the setup code", emptyList<String>(), asked)
        flow.enter(CODE, "07")
        assertEquals("nor before somebody has looked at the name", emptyList<String>(), asked)
        flow.confirm()
        assertEquals(listOf("rights"), asked)
        allFiles = true
        flow.returned()
        flow.returned()
        assertEquals(QrState.Help("r204-07"), flow.state.value)
        assertFalse(state.finished)
        helps = true
        flow.returned()
        assertEquals(QrState.Done, flow.state.value)
        assertEquals(1, accepted)
    }

    @Test
    fun `the remote control can wait, and a teacher tablet does not need it`() = runBlocking {
        helps = false
        val teacher = flow(seal(mapOf("admin.json" to ADMIN_JSON), role = "teacher"))
        teacher.skipHelp()
        assertTrue("nothing to skip yet", teacher.state.value is QrState.Code)
        teacher.enter(CODE, "00")
        teacher.confirm()
        assertEquals(QrState.Done, teacher.state.value)
        state.finished = false
        val pupil = flow(seal(mapOf("admin.json" to ADMIN_JSON)))
        pupil.enter(CODE, "07")
        pupil.confirm()
        pupil.skipHelp()
        assertEquals(QrState.Done, pupil.state.value)
        assertTrue(state.finished)
    }

    @Test
    fun `finds its number in the list, and lets it be typed otherwise`() = runBlocking {
        val hashes = listOf("R52A", "R52B").map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).copyOf(4) }.reduce(ByteArray::plus)
        val list = JSONArray().put(JSONArray(listOf("r205", "09", Base64.getUrlEncoder().withoutPadding().encodeToString(hashes))))
        val sealed = seal(mapOf("admin.json" to ADMIN_JSON), tablets = list)
        flow(sealed).run {
            enter(CODE, " ")
            assertEquals(QrState.Name("r205-10"), state.value)
            change()
            enter(CODE, "03")
            assertEquals("what is typed counts, with the room of the code", QrState.Name("r204-03"), state.value)
        }
        assertEquals("asked only without a number", listOf("serial"), asked)
        for (other in listOf("R52X", null)) {
            serial = other
            flow(sealed).run { enter(CODE, ""); assertEquals(QrState.Message.NOT_LISTED, message()) }
        }
        asked.clear()
        flow(seal(mapOf("admin.json" to ADMIN_JSON))).run { enter(CODE, ""); assertEquals(QrState.Message.NO_NUMBER, message()) }
        assertEquals("a code without a list does not ask for the serial number", emptyList<String>(), asked)
        assertFalse(state.finished)
    }

    @Test
    fun `asks again after a mistake`() = runBlocking {
        val flow = flow(seal(mapOf("admin.json" to ADMIN_JSON)))
        flow.enter("00000-00000", "07")
        assertEquals(QrState.Message.WRONG_CODE, flow.message())
        for (number in listOf("0 7", "7/", "x".repeat(70))) {
            flow.enter(CODE, number)
            assertEquals(number, QrState.Message.WRONG_NUMBER, flow.message())
        }
        assertFalse(state.finished || staged.hasFiles())
        flow.enter(CODE, "007")
        assertEquals("a typing error is seen", QrState.Name("r204-007"), flow.state.value)
        flow.change()
        assertEquals(QrState.Code(), flow.state.value)
        assertFalse(staged.hasFiles())
        flow.enter(CODE, "07")
        flow.confirm()
        assertEquals(QrState.Done, flow.state.value)
        assertEquals("r204-07", config.settings()!!.device.name)
    }

    @Test
    fun `refuses what cannot be used`() = runBlocking {
        assertEquals(QrState.Message.UNREADABLE, flow("2.a.b.c").run { enter(CODE, "1"); message() })
        val files = mapOf("admin.json" to ADMIN_JSON, "network.json" to """{"version": 1, "wifi": {"ssid": "S", "password": "short"}}""")
        val flow = flow(seal(files))
        flow.enter(CODE, "07")
        assertEquals(QrState.Message.BAD_FILES, flow.message())
        val problem = (flow.state.value as QrState.Code).problems.single()
        assertTrue(problem.de, problem.de.startsWith("network.json: "))
        assertFalse("short" in problem.de + problem.en)

        owner = false
        val notOwner = flow(seal(mapOf("admin.json" to ADMIN_JSON)))
        notOwner.enter(CODE, "07")
        notOwner.confirm()
        assertEquals(QrState.Message.BAD_FILES, notOwner.message())
        assertEquals(0, accepted)
        assertFalse(state.finished)
    }

    @Test
    fun `leaves nothing for the setup over USB`() = runBlocking {
        allFiles = false
        val flow = flow(seal(mapOf("admin.json" to ADMIN_JSON)))
        flow.enter(CODE, "07")
        assertTrue(ConfigFile.ADMIN in staged.files())
        flow.useUsbInstead()
        assertEquals(QrState.Done, flow.state.value)
        assertFalse(staged.hasFiles() || state.finished)
        assertEquals(0, accepted)
    }

    private companion object {
        const val CODE = "ABCDE-12345"
    }
}
