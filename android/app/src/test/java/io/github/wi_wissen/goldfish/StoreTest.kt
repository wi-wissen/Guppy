package io.github.wi_wissen.goldfish

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.store.AdminAuth
import io.github.wi_wissen.goldfish.store.Arranged
import io.github.wi_wissen.goldfish.store.ConfigEditor
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.LocalState
import io.github.wi_wissen.goldfish.store.PasswordHash
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.security.GeneralSecurityException

@RunWith(AndroidJUnit4::class)
class StoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val state = LocalState(ApplicationProvider.getApplicationContext<Context>())
    private val store by lazy { ConfigStore(folder.root.resolve("config"), testBox()) }

    @Test
    fun `password hash accepts only the password`() {
        val hash = PasswordHash.create("Schlüssel", iterations = 1000)
        assertTrue(PasswordHash.verify("Schlüssel", hash))
        assertTrue("decomposed umlaut", PasswordHash.verify("Schlu\u0308ssel", hash))
        assertFalse(PasswordHash.verify("schlüssel", hash))
        assertFalse(hash.contains("Schl"))
        listOf("", "x", "a\$b\$c\$d", hash.dropLast(5), hash.replace("pbkdf2-sha256", "none")).forEach {
            assertFalse(it, PasswordHash.verify("Schlüssel", it))
        }
        assertNotEquals("salted", hash, PasswordHash.create("Schlüssel", iterations = 1000))
    }

    @Test
    fun `box notices every change`() {
        val sealed = testBox().seal("secret".toByteArray())
        assertArrayEquals("secret".toByteArray(), testBox().open(sealed))
        sealed[sealed.size - 1] = (sealed.last() + 1).toByte()
        assertThrows(GeneralSecurityException::class.java) { testBox().open(sealed) }
    }

    @Test
    fun `configuration is encrypted and complete`() {
        store.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.NETWORK to NETWORK_JSON)
        val again = ConfigStore(folder.root.resolve("config"), testBox()).settings()!!
        assertEquals("r204-07", again.device.name)
        assertEquals("School", again.network?.wifi?.ssid)
        folder.root.walk().filter { it.isFile }.forEach {
            val text = it.readBytes().toString(Charsets.ISO_8859_1)
            assertFalse(it.name, text.contains("wifi-secret-1") || text.contains("School"))
        }
        store.fill(ConfigFile.DEVICE to DEVICE_JSON)
        assertNull("a file that is no longer sent is gone", store.settings()!!.network)
    }

    @Test
    fun `a damaged file is no empty file`() {
        store.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.ANDROID to """{"version": 1}""")
        folder.root.resolve("config/android.json.sealed").writeBytes(ByteArray(40))
        assertNull(ConfigStore(folder.root.resolve("config"), testBox()).settings())
    }

    @Test
    fun `an app the school installs is on the start screen, also without all apps`() {
        fun fill(allApps: Boolean, vararg apps: String) = store.take(
            mapOf(ConfigFile.ANDROID to """{"version": 1, "apps": [${apps.joinToString { """{"package": "$it", "source": "fdroid"}""" }}], "home": {"dock": ["a.dock"], "pages": [["a.one"], ["a.two"]], "all_apps": $allApps}}""".toByteArray()), null, null,
        )
        fun pages() = store.settings()!!.android.home!!.pages.map { page -> page.map { (it as HomeEntry.Item).item } }
        store.fill(ConfigFile.DEVICE to DEVICE_JSON)
        fill(true, "a.dock", "a.new")
        assertEquals("there it is in all apps", listOf(listOf("a.one"), listOf("a.two")), pages())
        fill(false, "a.dock", "a.new")
        assertEquals(listOf(listOf("a.one"), listOf("a.two", "a.new")), pages())
        assertEquals("the school's own is untouched", 2, store.schoolHome()!!.entries.size)

        // An admin takes it away on the tablet.
        assertTrue(store.arrange(Arranged.IN_FORCE, store.schoolHome()!!.copy(pages = listOf(listOf(HomeEntry.Item("a.two"))))))
        assertEquals(listOf(listOf("a.two")), pages())
        fill(false, "a.dock", "a.new", "a.later")
        assertEquals("a later one comes", listOf(listOf("a.two", "a.later")), pages())
    }

    @Test
    fun `a start screen arranged by hand holds until the school changes its own`() {
        fun android(home: String) = """{"version": 1, "apps": [{"package": "a.b", "source": "fdroid"}]$home}"""
        fun home() = ConfigStore(folder.root.resolve("config"), testBox()).settings()!!.android.home
        val school = HomeLayout(listOf("a.b"))
        val own = HomeLayout(emptyList(), listOf(listOf(HomeEntry.Folder("Übung \"7b\"", listOf("c.d", "https://example.org/")), HomeEntry.Item("a.b"))), allApps = false)
        store.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.ANDROID to android(""", "home": {"dock": ["a.b"]}"""))
        assertEquals(school, store.settings()!!.android.home)

        assertTrue(store.arrange(Arranged.IN_FORCE, own))
        assertEquals(own, store.settings()!!.android.home)
        assertEquals("after a restart", own, home())
        assertEquals("the rest is the school's", listOf("a.b"), store.settings()!!.android.apps.map { it.packageName })
        assertEquals(school, store.schoolHome())
        assertFalse("nothing could be opened", store.arrange(Arranged.IN_FORCE, HomeLayout(allApps = false)))
        assertFalse("five in the dock", store.arrange(Arranged.IN_FORCE, HomeLayout(List(5) { "a.b$it" })))
        assertEquals(own, home())

        store.take(mapOf(ConfigFile.ANDROID to android(""", "home": { "all_apps": true, "dock": ["a.b"] }""").toByteArray()), null, null)
        assertEquals("the same start screen, written differently", own, home())
        store.take(mapOf(ConfigFile.ANDROID to android(""", "home": {"dock": ["c.d"]}""").toByteArray()), null, null)
        assertEquals(listOf("c.d"), home()!!.dock)
        store.take(mapOf(ConfigFile.ANDROID to android(""", "home": {"dock": ["a.b"]}""").toByteArray()), null, null)
        assertEquals("it does not come back", school, home())

        assertTrue(store.arrange(Arranged.DRAFT, own))
        assertEquals("a draft changes nothing", school, home())
        assertEquals(own, store.arranged(Arranged.DRAFT))
        assertTrue(store.arrange(Arranged.IN_FORCE, own) && store.arrange(Arranged.IN_FORCE, null))
        assertEquals("back to the school's", school, home())
        store.arrange(Arranged.IN_FORCE, own)
        store.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.ANDROID to android(""", "home": {"dock": ["a.b"]}"""))
        assertEquals("set up anew", school, home())
        assertNull(store.arranged(Arranged.DRAFT))
    }

    @Test
    fun `a tablet without a start screen of the school can be arranged too`() {
        store.fill(ConfigFile.DEVICE to DEVICE_JSON)
        assertTrue(store.arrange(Arranged.IN_FORCE, HomeLayout(listOf("a.b"))))
        assertEquals(listOf("a.b"), store.settings()!!.android.home?.dock)
        assertNull(store.schoolHome())
        val file = folder.root.resolve("config/android.json.sealed")
        file.writeBytes(ByteArray(40))
        assertNull("damaged", store.arranged(Arranged.IN_FORCE))
        file.delete()
        assertEquals("but not forgotten", listOf("a.b"), store.arranged(Arranged.IN_FORCE)?.dock)
    }

    @Test
    fun `admin password never enters the store`() {
        assertThrows(IllegalArgumentException::class.java) {
            store.fill(ConfigFile.ADMIN to ADMIN_JSON)
        }
    }

    @Test
    fun `editor keeps unknown parts and refuses bad values`() {
        store.fill(
            ConfigFile.DEVICE to """{"version": 1, "room": "r1", "number": "1", "updates": "testing", "cache": true}""",
            ConfigFile.NETWORK to NETWORK_JSON,
        )
        val editor = ConfigEditor(store)
        assertTrue(editor.setDevice(" R204 ", "09", teacher = true).isEmpty())
        val device = store.settings()!!.device
        assertEquals("r204-09", device.name)
        assertEquals(DeviceRole.TEACHER, device.role)
        assertEquals("testing", device.updates)
        assertTrue(editor.setDevice("r204", "09", teacher = false).isEmpty())
        assertEquals(DeviceRole.PUPIL, store.settings()!!.device.role)

        assertTrue(editor.setDevice("not a room", "09", teacher = false).isNotEmpty())
        assertEquals("nothing changed", "r204-09", store.settings()!!.device.name)
    }

    @Test
    fun `editor changes wifi`() {
        store.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.NETWORK to NETWORK_JSON)
        val editor = ConfigEditor(store)
        fun wifi() = store.settings()!!.network!!.wifi!!
        assertTrue(editor.setWifi("School", null, hidden = true).isEmpty())
        assertEquals("wifi-secret-1", wifi().password)
        assertTrue(wifi().hidden)
        assertTrue(editor.setWifi("Other", "", hidden = false).isEmpty())
        assertNull(wifi().password)
        assertTrue("too short", editor.setWifi("Other", "short", hidden = false).isNotEmpty())
        assertTrue(editor.setKiosk(true, listOf("org.example.app")).isEmpty())
        assertTrue(store.settings()!!.android.kiosk.enabled)
        assertTrue("no app", editor.setKiosk(true, emptyList()).isNotEmpty())
        assertTrue(editor.setKiosk(true, listOf("https://anton.app/")).isEmpty())
        assertEquals(listOf("https://anton.app/"), store.settings()!!.android.kiosk.webApps)
    }

    @Test
    fun `guessing the password gets slow and survives a restart`() {
        var now = 1_000_000L // since the start, so not to be changed in the Android settings
        var boot = 3
        val hash = PasswordHash.create("right", iterations = 1000)
        fun auth() = AdminAuth(state, { hash }, { boot }, { now })
        repeat(AdminAuth.FREE_ATTEMPTS - 1) { assertEquals(AdminAuth.Result.Wrong, auth().check("wrong")) }
        assertEquals(AdminAuth.Result.Wait(30), auth().check("wrong"))
        assertEquals("also with the right one", AdminAuth.Result.Wait(30), auth().check("right"))
        now += 30_000
        assertEquals(AdminAuth.Result.Wait(60), auth().check("wrong"))
        now += 60_000
        assertEquals(AdminAuth.Result.Ok, auth().check("right"))
        repeat(AdminAuth.FREE_ATTEMPTS - 1) { assertEquals(AdminAuth.Result.Wrong, auth().check("wrong")) }
        assertEquals(AdminAuth.Result.Wait(30), auth().check("wrong"))

        boot++
        now = 10_000
        assertEquals("a restart does not end the wait, it begins again", AdminAuth.Result.Wait(20), auth().check("right"))
        now = 30_000
        assertEquals(0, auth().remainingWait())
        boot++
        now = 5_000
        assertEquals("over is over", AdminAuth.Result.Ok, auth().check("right"))
    }

    @Test
    fun `a changed admin password of the school server counts from then on`() {
        store.fill(ConfigFile.DEVICE to DEVICE_JSON)
        val own = store.passwordHash()
        store.take(emptyMap(), null, passwordHash = null)
        assertEquals(own, store.passwordHash())
        // openssl passwd -6 -salt saltstring 'Hello world!'
        val hash = "\$6\$saltstring\$svn8UoSVapNtMuq1ukKS4tPQd8iKwSMHWjl/O817G3uBnIFNjnQJuesI68u4OTLiBFdcbYEdFCoEOfaS35inz1"
        store.take(emptyMap(), null, hash)
        val auth = AdminAuth(state, store::passwordHash, { 1 }, { 0 })
        assertEquals(AdminAuth.Result.Wrong, auth.check("hello world!"))
        assertEquals(AdminAuth.Result.Ok, auth.check("Hello world!"))
        assertFalse("damaged", PasswordHash.verify("Hello world!", hash.dropLast(1)))
    }

    @Test
    fun `without a stored password nobody gets in`() {
        assertEquals(AdminAuth.Result.Wrong, AdminAuth(state, { null }, { 1 }, { 0 }).check(""))
    }
}
