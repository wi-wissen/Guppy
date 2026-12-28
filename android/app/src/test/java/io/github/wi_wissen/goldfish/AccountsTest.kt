package io.github.wi_wissen.goldfish

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import android.os.UserManager
import android.provider.Settings
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.accounts.AccountControl
import io.github.wi_wissen.goldfish.accounts.AccountProblem
import io.github.wi_wissen.goldfish.accounts.Added
import io.github.wi_wissen.goldfish.accounts.Handout
import io.github.wi_wissen.goldfish.admin.AndroidDeviceControl
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.config.ConfigFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch

class FakeAccounts : AccountControl {
    override var isAccount = false
    val there = mutableMapOf<Long, String?>()
    var refuses: AccountProblem? = null
    var takesPassword = true
    var removes = true
    var switches = true
    var breaks = false
    var front = 0L
    var handout: Handout? = null
    val taken = mutableListOf<String>()
    var left = false
    private var last = 10L

    override fun users() = there.keys.toSet()
    override fun add(name: String): Added = refuses?.let { Added.Refused(it) } ?: Added.User(++last).also { there[it.serial] = null }
    override suspend fun setPassword(user: Long, password: String) = takesPassword.also { if (it) there[user] = password }
    override fun switchTo(user: Long) = if (breaks) throw SecurityException() else switches.also { if (it) front = user }
    override suspend fun remove(user: Long) = removes.also { if (it) there -= user }
    override fun join() = Unit
    override fun setOwnPassword(password: String) = takesPassword
    override suspend fun fetch() = handout
    override fun takeOver(packageName: String) { taken += packageName }
    override suspend fun leave() = true.also { left = true }
    var closed = 0L
    override suspend fun bringBack(user: Long) = switches.also { if (it) front = 0L }
    override suspend fun close(user: Long) { closed = user }
}

@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, qualifiers = "de-w1280dp-h800dp-land-mdpi")
class AccountsTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private val graph = app.graph
    private val android = app.accounts

    private fun setUp(device: String = DEVICE_JSON) {
        graph.config.fill(ConfigFile.DEVICE to device, ConfigFile.ANDROID to ANDROID)
        graph.state.finished = true
        graph.state.lastResetBoot = graph.bootCount()
    }

    private fun add(name: String = "Frau Müller", password: String = "geheim12") = runBlocking { graph.accounts.add(name, password) }

    @Test
    fun `an account has a password from the first moment on, or it is not there`() {
        setUp()
        assertNull(add())
        assertEquals(listOf("Frau Müller"), graph.accounts.list.value.map { it.name })
        assertEquals(listOf<String?>("geheim12"), android.there.values.toList())

        android.takesPassword = false
        assertEquals(AccountProblem.PASSWORD, add("Herr Weber", "123"))
        assertEquals("nothing half is left", 1, android.there.size)
        assertEquals(1, graph.accounts.list.value.size)

        android.refuses = AccountProblem.TOO_MANY
        assertEquals(AccountProblem.TOO_MANY, add("Herr Weber"))
    }

    @Test
    fun `what was interrupted is removed at the next start`() = runBlocking {
        setUp()
        add()
        val known = graph.accounts.list.value.single()
        android.there[99] = null // Guppy died before the password was set
        graph.accounts.tidy()
        assertEquals(setOf(known.user), android.there.keys)
        android.there.clear()
        graph.accounts.tidy()
        assertTrue("Android no longer has it", graph.accounts.list.value.isEmpty())
    }

    @Test
    fun `an account that Android keeps stays in the list`() = runBlocking {
        setUp()
        add()
        android.removes = false
        assertFalse(graph.accounts.remove(graph.accounts.list.value.single()))
        assertEquals(1, graph.accounts.list.value.size)
        android.removes = true
        assertTrue(graph.accounts.remove(graph.accounts.list.value.single()))
        assertTrue(graph.accounts.list.value.isEmpty())
    }

    @Test
    fun `asks who signs in only if there is a choice or the school wants it`() {
        setUp()
        graph.accounts.offer()
        assertFalse("only the shared account", graph.accounts.choosing.value)
        add()
        graph.accounts.offer()
        assertTrue(graph.accounts.choosing.value)
        graph.accounts.chooseShared()
        assertFalse(graph.accounts.choosing.value)
        runBlocking { graph.accounts.removeAll() }

        setUp("""{"version": 1, "room": "r204", "number": "07", "login": "screen"}""")
        graph.accounts.offer()
        assertTrue(graph.accounts.choosing.value)
    }

    @Test
    fun `gets how the start screen looks and nothing secret`() {
        setUp()
        graph.config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.ANDROID to ANDROID, ConfigFile.NETWORK to """{"version": 1, "wifi": {"ssid": "Schule", "password": "geheim-wlan"}}""")
        graph.config.wallpaper.writeBytes(byteArrayOf(1, 2, 3))
        add()
        val account = graph.accounts.list.value.single()
        assertNull("not for a stranger", graph.accounts.handout(account.user + 1))
        val sent = ByteArrayOutputStream().also { graph.accounts.handout(account.user)!!.write(it) }.toByteArray()
        assertFalse("geheim" in sent.decodeToString())
        val back = Handout.read(ByteArrayInputStream(sent))
        assertEquals(setOf(ConfigFile.DEVICE, ConfigFile.ANDROID), back.files.keys)
        assertEquals("Frau Müller", back.account)
        assertArrayEquals(byteArrayOf(1, 2, 3), back.wallpaper)
        assertThrows(IOException::class.java) { Handout.read(ByteArrayInputStream(sent.copyOf(sent.size - 5))) }
    }

    @Test
    fun `while another account is in front no rule for pupils holds for the whole tablet`() {
        setUp()
        val rules = app.device.restrictions
        graph.applySettings()
        assertTrue(graph.blocks.set(Block.STORAGE, true, null))
        assertTrue(rules.containsAll(listOf(UserManager.DISALLOW_SMS, UserManager.DISALLOW_AIRPLANE_MODE, UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA)))
        add()
        graph.onProcessStart()
        assertTrue(runBlocking { graph.enter(graph.accounts.list.value.single()) })
        until("lifted") { rules.none { it in listOf(UserManager.DISALLOW_SMS, UserManager.DISALLOW_AIRPLANE_MODE, UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA) } }
        assertTrue("but the tablet stays managed", rules.containsAll(listOf(UserManager.DISALLOW_FACTORY_RESET, UserManager.DISALLOW_SAFE_BOOT, UserManager.DISALLOW_ADD_USER)))
        assertFalse("nobody is led away from the settings of the other account", graph.settingsGuard.isClosed || graph.settingsGuard.isLeading.value)
        assertTrue("the teacher still wants it", Block.STORAGE in graph.blocks.active.value)
        assertTrue("also a new block waits", graph.blocks.set(Block.MEDIA, true, null))
        assertFalse(UserManager.DISALLOW_USB_FILE_TRANSFER in rules)
        assertTrue("known after a crash too", graph.state.awayBoot == graph.bootCount())

        graph.accounts.onFront(true)
        until("back") { rules.containsAll(listOf(UserManager.DISALLOW_SMS, UserManager.DISALLOW_AIRPLANE_MODE, UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA, UserManager.DISALLOW_USB_FILE_TRANSFER)) }
    }

    @Test
    fun `the accessibility service is away while another account is in front`() {
        val service = ComponentName(app, GuppyAccessibilityService::class.java)
        val control = AndroidDeviceControl(app)
        val settings = app.contentResolver
        fun named() = Settings.Secure.getString(settings, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        fun component() = app.packageManager.getComponentEnabledSetting(service)

        shadowOf(app).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        Settings.Secure.putString(settings, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "org.example/org.example.Reader")
        control.enableAccessibility()
        control.setAccessibilityPaused(true)
        assertEquals("another service stays", "org.example/org.example.Reader", named())
        control.setAccessibilityPaused(false)
        assertTrue(control.isAccessibilityEnabled() && "org.example/org.example.Reader" in named())

        // After a setup with a QR code only a person could switch it on again.
        shadowOf(app).denyPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        control.setAccessibilityPaused(true)
        assertTrue("the switch of the person stays", control.isAccessibilityEnabled())
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, component())
        control.setAccessibilityPaused(false)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, component())
    }

    @Test
    fun `the accessibility service comes back however the way back was`() {
        setUp()
        val device = app.device
        // Guppy has died while another account was in front, and the start screen is there before anything else has run.
        graph.state.awayBoot = graph.bootCount()
        val died = AppGraph(app, device, testBox(), app.server, classroomPort = 0, accountControl = android)
        assertTrue(died.accounts.away.value)
        device.serviceRests = true
        val gate = CountDownLatch(1)
        repeat(Runtime.getRuntime().availableProcessors() + 2) { CoroutineScope(Dispatchers.Default).launch { gate.await() } } // nothing in the background gets on
        try {
            died.onProcessStart()
            died.accounts.onFront(true)
        } finally {
            gate.countDown()
        }
        until("back after a crash") { !device.serviceRests }
        died.scope.cancel()

        // It was refused once: the next time the start screen comes, it is asked for again.
        device.serviceRests = true
        graph.accounts.onFront(true)
        graph.onStartScreen()
        until("asked for again") { !device.serviceRests }

        // Android throws in the middle of the change.
        add()
        device.serviceRests = true
        android.breaks = true
        assertThrows(SecurityException::class.java) { runBlocking { graph.enter(graph.accounts.list.value.single()) } }
        assertFalse(graph.accounts.away.value)
        assertFalse(device.serviceRests)
    }

    @Test
    fun `the shared account comes back where Android does not sign out`() {
        setUp()
        add()
        val account = graph.accounts.list.value.single()
        var changes = 0
        assertTrue(runBlocking { graph.accounts.enter(account) { changes++ } })
        assertTrue(runBlocking { graph.accounts.enter(account) { changes++ } })
        assertEquals("touched twice is one change", 1, changes)
        assertEquals(account.user, android.front)
        assertFalse("only for an account of here", runBlocking { graph.accounts.bringBack(99, graph.scope) })
        assertTrue(runBlocking { graph.accounts.bringBack(account.user, graph.scope) })
        assertEquals(0L, android.front)
        until("its files are closed") { android.closed == account.user }
    }

    @Test
    fun `an account that does not open changes nothing`() {
        setUp()
        add()
        android.switches = false
        assertFalse(runBlocking { graph.enter(graph.accounts.list.value.single()) })
        assertFalse(graph.accounts.away.value)
    }

    @Test
    fun `the start screen asks, and the shared account needs no password`() {
        setUp()
        add()
        graph.accounts.offer()
        graph.newSession.value = false
        Robolectric.buildActivity(HomeActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        compose.waitUntil(20_000) { shows("Wer meldet sich an?") }
        compose.onNodeWithText("Frau Müller").performClick()
        compose.waitUntil(20_000) { android.front != 0L }
        assertTrue("comes back to the question", graph.accounts.choosing.value)
        compose.onNodeWithText("Schule").performClick()
        compose.waitUntil(20_000) { !shows("Wer meldet sich an?") }
        assertFalse(graph.accounts.choosing.value)
    }

    private fun shows(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    @Test
    fun `in an account there is the start screen, and neither a reset nor a device setup`() {
        android.isAccount = true
        app.device.isDeviceOwner = false
        android.handout = Handout(mapOf(ConfigFile.DEVICE to DEVICE_JSON.toByteArray(), ConfigFile.ANDROID to ANDROID.toByteArray()), null, "Frau Müller")
        graph.onProcessStart()
        until("the settings are there") { graph.state.finished && android.taken.isNotEmpty() }
        assertEquals("Frau Müller", graph.ownAccount.name.value)
        assertTrue("the app of the school", "org.example.app" in android.taken)
        assertTrue("a new day or a restart empties nothing", graph.state.lastResetBoot == -1 && app.device.cleared.isEmpty())
        assertFalse(graph.reset.start())
        assertTrue(app.device.restrictions.isEmpty())
        assertFalse("no teacher on it", graph.teacher.isOffered)
        assertFalse(graph.settingsGuard.isClosed || graph.settingsGuard.isLeading.value)

        val state = StartTiles(app).state(graph.config.settings()!!)
        assertTrue(state.ownAccount && !state.files)
        assertEquals("Frau Müller", state.user)

        Robolectric.buildActivity(SettingsActivity::class.java).setup()
        compose.waitUntil(20_000) { shows("Frau Müller") }
        assertFalse(shows("Zurücksetzen") || shows("Geräte-Einrichtung"))

        assertTrue(runBlocking { graph.signOut() })
        assertTrue(android.left)
        assertTrue(app.device.cleared.isEmpty())
    }

    @Test
    fun `the first password is set once`() {
        android.isAccount = true
        app.device.isScreenLockSet = true
        assertFalse("nobody changes it from outside", graph.ownAccount.setFirstPassword("anderes"))
    }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!condition()) {
            assertTrue(what, System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    private companion object {
        const val ANDROID = """{"version": 1, "apps": [{"package": "org.example.app", "source": "fdroid"}]}"""
    }
}
