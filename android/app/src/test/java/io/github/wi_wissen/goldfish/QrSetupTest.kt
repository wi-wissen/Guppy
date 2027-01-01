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
import io.github.wi_wissen.goldfish.store.AdminRight
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.LocalState
import io.github.wi_wissen.goldfish.store.PasswordHash
import kotlinx.coroutines.runBlocking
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
import java.util.Base64
import java.util.zip.Deflater

@RunWith(AndroidJUnit4::class)
class QrSetupTest {
    @get:Rule val folder = TemporaryFolder()
    private val state = LocalState(ApplicationProvider.getApplicationContext<Context>())
    private val staged by lazy { SetupStore(folder.root.resolve("setup-qr"), testBox()) }
    private val config by lazy { ConfigStore(folder.root.resolve("config"), testBox()) }
    private var allFiles = true
    private val asked = mutableListOf<String>()
    private val tablet = object : QrSetupFlow.Tablet {
        override fun grantOwnRights() { asked += "rights" }
        override val hasAllFiles get() = allFiles
    }
    private var owner = true
    private var accepted = 0

    private fun flow(settings: String) = QrSetupFlow(
        settings, staged,
        SetupFinisher(staged, config, state, { SetupRights(owner, true, allFiles, true) }, { true }, { PasswordHash.create(it, 1000) }),
        tablet,
    ) { accepted++ }

    private val website = JSONObject(File("../../shared/qr-fixtures/codes.json").readText())

    /** Open settings as the website makes them; sealed ones are in the test of `:config`. */
    private fun open(files: Map<String, String> = emptyMap(), room: String? = null, number: String? = null, role: String = "pupil"): String {
        val json = JSONObject().put("room", room).put("number", number).put("role", role).put("admin", HASH).put("main", HASH).put("files", JSONObject(files)).toString().toByteArray()
        val deflater = Deflater(9, true).apply { setInput(json); finish() }
        val packed = ByteArray(json.size + 100).let { it.copyOf(deflater.deflate(it)) }
        return "0." + Base64.getUrlEncoder().withoutPadding().encodeToString(packed)
    }

    @Test
    fun `takes over every code of the website`() = runBlocking {
        val codes = website.getJSONArray("codes")
        for (at in 0 until codes.length()) {
            val made = codes.getJSONObject(at)
            val name = made.getString("name")
            val content = made.getJSONObject("content")
            state.clear()
            accepted = 0
            val flow = flow(made.getString("text"))
            flow.start()
            if (!made.isNull("code")) {
                assertEquals(name, QrState.Code(), flow.state.value)
                flow.enter("00000-00000")
                assertEquals(name, QrState.Code(wrong = true), flow.state.value)
                flow.enter(made.getString("code").lowercase().replace("-", " "))
            }
            if (!content.has("number")) {
                assertEquals(name, QrState.Place(content.optString("room")), flow.state.value)
                assertEquals("nothing is accepted before somebody has seen the name", 0, accepted)
                flow.place(" R204", "07 ")
                assertEquals(name, QrState.Name("r204-07"), flow.state.value)
                assertEquals(name, 0, accepted)
                flow.confirm()
            } // with both nothing is asked
            assertEquals(name, QrState.Done, flow.state.value)
            assertEquals(name, 1, accepted)
            assertTrue(name, state.finished && state.policiesPending)
            assertEquals(name, "r204-07", config.settings()!!.device.name)
            assertEquals(name, "Schule", config.settings()!!.network!!.wifi!!.ssid)
            assertTrue(name, PasswordHash.verify(website.getString("password"), config.passwordHash(AdminRight.ADMIN)!!))
            assertTrue(name, PasswordHash.verify(website.getString("mainPassword"), config.passwordHash(AdminRight.MAIN)!!))
            assertFalse("nothing staged is left", staged.hasFiles())
        }
    }

    @Test
    fun `waits for the access to all files`() = runBlocking {
        allFiles = false
        val flow = flow(open(room = "r204", number = "07"))
        flow.start()
        assertEquals(QrState.Files("r204-07"), flow.state.value)
        flow.returned()
        assertEquals("still without it", QrState.Files("r204-07"), flow.state.value)
        assertFalse(state.finished)
        assertNull(config.settings())
        allFiles = true
        flow.returned()
        assertEquals(QrState.Done, flow.state.value)
        assertTrue(state.finished)
        assertEquals(1, accepted)
    }

    @Test
    fun `takes rights only after the name is settled, and shows the name afterwards`() = runBlocking {
        for (role in listOf("pupil", "teacher")) {
            asked.clear()
            state.clear()
            val flow = flow(open(role = role))
            flow.start()
            flow.place("r204", "07")
            assertEquals(emptyList<String>(), asked)
            flow.confirm()
            assertEquals(listOf("rights"), asked)
            assertEquals(QrState.Done, flow.state.value)
            assertTrue(role, state.finished && state.nameToShow)
        }
    }

    @Test
    fun `asks again after a mistake`() = runBlocking {
        val flow = flow(open(room = "r204"))
        flow.start()
        for ((room, number) in listOf("r204" to "0 7", "r204" to "7/", "r 204" to "07", "" to "07", "r204" to "x".repeat(70))) {
            flow.place(room, number)
            assertEquals("what was typed stays", QrState.Place(room, number, wrong = true), flow.state.value)
        }
        assertFalse(state.finished || staged.hasFiles())
        flow.place("r205", "007")
        assertEquals("a typing error is seen, and the room can be changed", QrState.Name("r205-007"), flow.state.value)
        flow.change()
        assertEquals(QrState.Place("r205", "007"), flow.state.value)
        assertFalse(staged.hasFiles())
        flow.place("r204", "07")
        flow.confirm()
        assertEquals(QrState.Done, flow.state.value)
        assertEquals("r204-07", config.settings()!!.device.name)
    }

    @Test
    fun `refuses what cannot be used`() = runBlocking {
        assertEquals(QrState.Failed(), flow("2.a").run { start(); state.value })
        val flow = flow(open(mapOf("network.json" to """{"version": 1, "wifi": {"ssid": "S", "password": "short"}}""")))
        flow.start()
        val problem = (flow.state.value as QrState.Failed).problems.single()
        assertTrue("before anybody types a name", problem.de.startsWith("network.json: "))
        assertFalse("short" in problem.de + problem.en)

        owner = false
        val notOwner = flow(open(room = "r204", number = "07"))
        notOwner.start()
        assertTrue((notOwner.state.value as QrState.Failed).problems.isNotEmpty())
        assertEquals(0, accepted)
        assertFalse(state.finished)
    }

    @Test
    fun `leaves nothing for the setup over USB`() = runBlocking {
        val flow = flow(open())
        flow.start()
        flow.place("r204", "07")
        assertTrue(ConfigFile.DEVICE in staged.files())
        flow.useUsbInstead()
        assertEquals(QrState.Done, flow.state.value)
        assertFalse(staged.hasFiles() || state.finished)
        assertEquals(0, accepted)
    }

    private companion object {
        const val HASH = "pbkdf2-sha256\$600000\$AAECAwQFBgcICQoLDA0ODw\$3zN80Jumuz8qi/ny7L1HPZ7o+vgUtzil+M7Y92CyGjM"
    }
}
