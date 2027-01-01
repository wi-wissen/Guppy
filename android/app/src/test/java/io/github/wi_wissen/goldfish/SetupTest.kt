package io.github.wi_wissen.goldfish

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.setup.FinishOutcome
import io.github.wi_wissen.goldfish.setup.GuidedSwitch
import io.github.wi_wissen.goldfish.setup.SetupFinisher
import io.github.wi_wissen.goldfish.setup.SetupRights
import io.github.wi_wissen.goldfish.setup.SetupStatus
import io.github.wi_wissen.goldfish.setup.SetupStore
import io.github.wi_wissen.goldfish.store.AdminRight
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.LocalState
import io.github.wi_wissen.goldfish.store.PasswordHash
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

@RunWith(AndroidJUnit4::class)
class SetupTest {
    @get:Rule val folder = TemporaryFolder()
    private val state = LocalState(ApplicationProvider.getApplicationContext<Context>())
    private val staged by lazy { SetupStore(folder.root.resolve("setup"), testBox()) }
    private val config by lazy { ConfigStore(folder.root.resolve("config"), testBox()) }
    private var rights = SetupRights(true, true, true, true)
    private val finisher by lazy { SetupFinisher(staged, config, state, { rights }, hash = { PasswordHash.create(it, 1000) }) }

    private fun send(name: String, text: String) = staged.write(name, text.byteInputStream())
    private fun codes(outcome: FinishOutcome) = (outcome as FinishOutcome.Refused).problems.map { it.code to it.file }

    @Test
    fun `finish takes everything over`() {
        send("device.json", DEVICE_JSON)
        send("admin.json", ADMIN_JSON)
        send("network.json", NETWORK_JSON)
        assertEquals(FinishOutcome.Accepted, finisher.finish())
        assertEquals("""{"ok":true}""", FinishOutcome.Accepted.toJson())
        assertEquals("""{"ok":true,"missing_switches":["remote_control"]}""", FinishOutcome.Accepted.toJson(listOf(GuidedSwitch.REMOTE_CONTROL)))
        assertTrue(state.finished && state.policiesPending)
        assertEquals("r204-07", config.settings()!!.device.name)
        assertTrue(PasswordHash.verify("correct horse", config.passwordHash(AdminRight.ADMIN)!!))
        assertTrue(PasswordHash.verify("battery staple", config.passwordHash(AdminRight.MAIN)!!))
        assertTrue("nothing staged is left", staged.files().isEmpty() && !staged.hasFiles())
        assertEquals("closed", FinishOutcome.Closed, finisher.finish())
    }

    @Test
    fun `teacher tablet is set up`() {
        send("device.json", TEACHER_JSON)
        send("admin.json", ADMIN_JSON)
        assertEquals(FinishOutcome.Accepted, finisher.finish())
        assertEquals(DeviceRole.TEACHER, config.settings()!!.device.role)
    }

    @Test
    fun `finish refuses and changes nothing`() {
        rights = SetupRights(deviceOwner = false, projectMedia = false, allFiles = true, secureSettings = true)
        send("device.json", """{"version": 1, "room": "r 1", "number": "1"}""")
        val refused = codes(finisher.finish())
        assertEquals("not_device_owner" to "", refused[0])
        assertEquals("missing_right" to "", refused[1])
        assertTrue("invalid_file" to "device.json" in refused)
        assertTrue("missing_file" to "admin.json" in refused)
        assertFalse(state.finished)
        assertNull(config.settings())

        // The next attempt continues with the staged files.
        rights = SetupRights(true, true, true, true)
        send("device.json", DEVICE_JSON)
        send("admin.json", ADMIN_JSON)
        assertEquals(FinishOutcome.Accepted, finisher.finish())
    }

    @Test
    fun `a hash is no admin password`() {
        send("device.json", DEVICE_JSON)
        send("admin.json", """{"version": 1, "password_hash": "${'$'}6${'$'}saltsalt${'$'}abcdefghijklmnop"}""")
        assertEquals(listOf("invalid_file" to "admin.json"), codes(finisher.finish()))
    }

    @Test
    fun `no tablet is without its main password`() {
        send("device.json", DEVICE_JSON)
        for (one in listOf("password", "root_password")) {
            send("admin.json", """{"version": 1, "$one": "correct horse"}""")
            assertFalse("the installer reads it in the status", staged.problems().getValue("admin.json").isEmpty())
            assertEquals(listOf("invalid_file" to "admin.json"), codes(finisher.finish()))
            assertFalse(state.finished)
        }
    }

    @Test
    fun `the school's key comes usable or not at all`() {
        send("device.json", DEVICE_JSON)
        send("admin.json", ADMIN_JSON)
        send("classroom.json", File("../../shared/config-fixtures/valid/classroom-shared-test-only-key.json").readText())
        assertEquals(listOf("invalid_file" to "classroom.json"), codes(finisher.finish()))
    }

    @Test
    fun `staged files are encrypted, limited and named`() {
        send("admin.json", ADMIN_JSON)
        folder.root.walk().filter { it.isFile }.forEach { assertFalse(it.readBytes().toString(Charsets.ISO_8859_1).let { text -> "horse" in text || "staple" in text }) }
        send("device.json", " ".repeat(GoldfishConfig.MAX_JSON_BYTES + 100))
        assertEquals("too_large", staged.problems().getValue("device.json").first().code.id)
        staged.write("wallpaper", "no picture".byteInputStream())
        assertTrue(staged.problems().getValue("wallpaper").isNotEmpty())
        listOf("other.json", "../device.json", "", "DEVICE.JSON", "status").forEach { assertFalse(it, SetupStore.accepts(it)) }
    }

    @Test
    fun `status holds no value from a file`() {
        send("device.json", DEVICE_JSON)
        send("network.json", """{"version": 1, "wifi": {"ssid": "School", "password": "short"}}""")
        val text = SetupStatus.toJson("0.1.0", 1, rights, false, staged.problems())
        val root = JSONObject(text)
        assertEquals(1, root.getInt("protocol"))
        listOf("device_owner", "project_media", "all_files", "secure_settings").forEach { assertTrue(it, root.getBoolean(it)) }
        assertTrue(root.getJSONObject("files").getJSONObject("device.json").getBoolean("ok"))
        assertFalse(root.getJSONObject("files").getJSONObject("network.json").getBoolean("ok"))
        assertFalse(text.contains("short\"") || text.contains("School"))
    }
}
