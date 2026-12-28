package io.github.wi_wissen.goldfish

import android.content.Context
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.admin.FactoryResetProtection
import io.github.wi_wissen.goldfish.admin.OwnRight
import io.github.wi_wissen.goldfish.admin.PolicyManager
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.config.Kiosk
import io.github.wi_wissen.goldfish.files.FileApp
import io.github.wi_wissen.goldfish.kiosk.FileGuard
import io.github.wi_wissen.goldfish.kiosk.KioskController
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PolicyTest {
    @get:Rule val folder = TemporaryFolder()
    private val state = LocalState(ApplicationProvider.getApplicationContext<Context>())
    private val device = FakeDevice()
    private val config by lazy { ConfigStore(folder.root.resolve("config"), testBox()) }
    private var boot = 1
    private var teacherHere = false
    private val policies = PolicyManager(device, state, testBox(), "own", { boot }) { teacherHere }

    @Test
    fun `the accessibility service comes back when somebody switches it off`() {
        policies.keepAccessibility()
        state.finished = true
        policies.keepAccessibility()
        assertEquals("before the setup, and while it is on", emptyList<String>(), device.calls)
        device.accessibilityOn = false
        policies.keepAccessibility()
        assertEquals(listOf("accessibility"), device.calls)
    }

    @Test
    fun `pupil tablet gets every protection of the specification`() {
        config.fill(
            ConfigFile.DEVICE to DEVICE_JSON,
            ConfigFile.ANDROID to """{"version": 1, "factory_reset_accounts": ["1234567890123"]}""",
        )
        assertEquals(emptyList<String>(), policies.apply(config.settings()!!))
        assertEquals((PolicyManager.ALL + PolicyManager.PUPIL + PolicyManager.PROJECTOR).toSet(), device.restrictions)
        listOf(
            UserManager.DISALLOW_FACTORY_RESET, UserManager.DISALLOW_SAFE_BOOT, UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_MODIFY_ACCOUNTS, UserManager.DISALLOW_DEBUGGING_FEATURES,
        ).forEach { assertTrue(it, policies.isActive(it)) }
        assertEquals(listOf("1234567890123"), device.factoryAccounts)
        assertEquals(FactoryResetProtection.ACTIVE, policies.factoryResetProtection)
        assertTrue("user_control [own]" in device.calls && "home true" in device.calls && "accessibility" in device.calls)
        assertTrue("keyguard_disabled true" in device.calls && "full_screen_notice" in device.calls)
        assertTrue(policies.removeScreenLock())
        policies.apply(config.settings()!!)
        assertEquals("registering again would disarm it", 1, device.calls.count { it == "token_registered" })
    }

    @Test
    fun `a teacher at a pupils' tablet may use a projector, but only as long`() {
        config.fill(ConfigFile.DEVICE to DEVICE_JSON)
        val none = PolicyManager.PROJECTOR.toSet()
        policies.apply(config.settings()!!)
        teacherHere = true
        policies.applyProjector(DeviceRole.PUPIL)
        assertEquals(emptySet<String>(), device.restrictions intersect none)
        policies.apply(config.settings()!!)
        assertEquals("new settings meanwhile", emptySet<String>(), device.restrictions intersect none)
        assertTrue("calls stay off", device.restrictions.containsAll(PolicyManager.PUPIL))
        teacherHere = false
        policies.applyProjector(DeviceRole.PUPIL)
        assertEquals(none, device.restrictions intersect none)
    }

    @Test
    fun `teacher tablet keeps its screen lock, and calls`() {
        device.restrictions += PolicyManager.PUPIL + PolicyManager.PROJECTOR // it was one of a pupil before
        config.fill(ConfigFile.DEVICE to TEACHER_JSON)
        policies.apply(config.settings()!!)
        assertTrue("screen_lock_required true" in device.calls && "keyguard_disabled false" in device.calls)
        assertFalse("token_registered" in device.calls)
        assertEquals(PolicyManager.ALL.toSet(), device.restrictions)
    }

    @Test
    fun `takes the rights that are missing, looks again, and says what Android refused`() {
        config.fill(ConfigFile.DEVICE to DEVICE_JSON)
        policies.apply(config.settings()!!)
        assertFalse("nothing to do", device.calls.any { it.startsWith("grant") })
        device.rights -= OwnRight.PICTURE
        assertEquals("repaired at the start", emptyList<String>(), policies.apply(config.settings()!!))
        assertEquals(listOf("grant android:project_media"), device.calls.filter { it.startsWith("grant") })
        device.rights.clear()
        device.broken += "grant android:manage_external_storage"
        assertEquals(listOf(OwnRight.FILES), policies.grantOwnRights())
        device.rights.clear()
        device.ignoresRights = true
        assertEquals("Android says nothing and does nothing", OwnRight.entries.filter { it.always }, policies.grantOwnRights())
        device.calls.clear()
        device.isDeviceOwner = false
        assertEquals(OwnRight.entries.filter { it.always }, policies.grantOwnRights())
        assertEquals("only as device owner", emptyList<String>(), device.calls)
    }

    @Test
    fun `one refused rule does not stop the others`() {
        config.fill(ConfigFile.DEVICE to DEVICE_JSON)
        device.broken += "restriction ${UserManager.DISALLOW_SAFE_BOOT}"
        assertEquals(listOf(UserManager.DISALLOW_SAFE_BOOT), policies.apply(config.settings()!!))
        assertEquals((PolicyManager.ALL + PolicyManager.PUPIL + PolicyManager.PROJECTOR).toSet() - UserManager.DISALLOW_SAFE_BOOT, device.restrictions)
        assertEquals(listOf(UserManager.DISALLOW_SAFE_BOOT), state.policyFailures)
    }

    @Test
    fun `usb debugging opened by the admin ends with the restart`() {
        config.fill(ConfigFile.DEVICE to DEVICE_JSON)
        policies.apply(config.settings()!!)
        policies.openUsb()
        policies.apply(config.settings()!!)
        assertFalse(policies.isActive(UserManager.DISALLOW_DEBUGGING_FEATURES))
        boot++
        policies.apply(config.settings()!!)
        assertTrue(policies.isActive(UserManager.DISALLOW_DEBUGGING_FEATURES))
    }

    @Test
    fun `installing lifts the rule only for that moment`() = runTest {
        state.finished = true
        config.fill(ConfigFile.DEVICE to DEVICE_JSON)
        policies.apply(config.settings()!!)
        policies.whileInstallAllowed { assertFalse(UserManager.DISALLOW_INSTALL_APPS in device.restrictions) }
        assertTrue(UserManager.DISALLOW_INSTALL_APPS in device.restrictions)
        runCatching { policies.whileInstallAllowed { error("broken file") } }
        assertTrue(UserManager.DISALLOW_INSTALL_APPS in device.restrictions)
        assertTrue(UserManager.DISALLOW_DEBUGGING_FEATURES in device.restrictions)
    }

    @Test
    fun `extra files lift the ban on unknown sources only for that moment`() = runTest {
        state.finished = true
        config.fill(ConfigFile.DEVICE to DEVICE_JSON)
        policies.apply(config.settings()!!)
        device.rights -= OwnRight.EXTRA_FILES
        policies.openUsb()
        policies.whileInstallAllowed {}
        assertFalse("open over USB", UserManager.DISALLOW_INSTALL_APPS in device.restrictions)
        policies.whileExtraFilesAllowed {
            assertFalse(UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES in device.restrictions)
            assertTrue(OwnRight.EXTRA_FILES in device.rights)
        }
        assertTrue("also while USB is open", UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES in device.restrictions)
        runCatching { policies.whileExtraFilesAllowed { error("no space") } }
        assertTrue(UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES in device.restrictions)
    }

    @Test
    fun `removing the management undoes everything first`() {
        config.fill(ConfigFile.DEVICE to DEVICE_JSON)
        policies.apply(config.settings()!!)
        policies.removeManagement()
        assertTrue(device.restrictions.isEmpty())
        assertEquals(emptyList<String>(), device.factoryAccounts)
        assertEquals("give_up", device.calls.last())
    }

    private fun TestScope.kiosk() = KioskController(device, state, "own", { boot }, { currentTime }, this) { it.startsWith("org.") || it in setOf("https://school.example/", "https://anton.app/") }

    @Test
    fun `kiosk, lock page and cover`() = runTest {
        val kiosk = kiosk()
        kiosk.setPermanent(Kiosk(true, listOf("org.a", "org.b")))
        assertTrue(kiosk.screen.value.pinned)
        assertEquals(setOf("own", "org.a", "org.b") to KioskController.KIOSK_FEATURES, device.lockTask)

        kiosk.setScreenLocked(true)
        assertEquals("no way out, apps stay open", setOf("own", "org.a", "org.b"), device.lockTask.first)
        assertEquals(KioskController.HELD_FEATURES, device.lockTask.second)
        kiosk.setCovered(true)
        assertEquals(KioskController.HELD_FEATURES, device.lockTask.second)
        kiosk.setCovered(false)
        assertEquals("locked while it was covered", KioskController.HELD_FEATURES, device.lockTask.second)
        kiosk.setCovered(true)
        kiosk.setScreenLocked(false)
        assertEquals("still covered", KioskController.HELD_FEATURES, device.lockTask.second)
        kiosk.setCovered(false)
        assertEquals(KioskController.KIOSK_FEATURES, device.lockTask.second)

        assertTrue("no change may touch the lock screen of Android", KioskController.KIOSK_FEATURES and KioskController.HELD_FEATURES != 0)

        kiosk.setPermanent(Kiosk(false, listOf("org.a")))
        assertFalse(kiosk.screen.value.pinned)
        assertEquals("this app always stays", setOf("own"), device.lockTask.first)
    }

    @Test
    fun `a kiosk has files only if its list names them`() = runTest {
        val kiosk = KioskController(device, state, "own", { boot }, { currentTime }, this, { setOf("files") }) { true }
        assertTrue(kiosk.filesAllowed)
        kiosk.setPermanent(Kiosk(true, listOf("org.a")))
        assertEquals("an exam with one app", setOf("own", "org.a"), device.lockTask.first)
        assertFalse(kiosk.filesAllowed)
        kiosk.startTemporary(listOf("org.b", "own"), 5)
        assertEquals(setOf("own", "org.b", "files"), device.lockTask.first)
        assertTrue(kiosk.filesAllowed)
        kiosk.endTemporary()
        assertFalse(kiosk.filesAllowed)
        kiosk.setPermanent(Kiosk(false, listOf("own", "org.a")))
        assertTrue(kiosk.filesAllowed)
        assertEquals("not over the lock page", setOf("own"), device.lockTask.first)
    }

    @Test
    fun `an app in an exam gets no file dialog of Android either`() = runTest {
        val kiosk = kiosk()
        val guard = FileGuard(device, "own", { "files" })
        backgroundScope.launch { guard.follow(kiosk.screen) }
        runCurrent()
        assertEquals(emptySet<String>(), device.suspended)
        kiosk.setPermanent(Kiosk(true, listOf("org.a")))
        runCurrent()
        assertEquals(setOf("files"), device.suspended)
        assertEquals("a dialog that is open already", listOf("files"), device.cleared)
        kiosk.setScreenLocked(true)
        kiosk.setScreenLocked(false)
        runCurrent()
        assertEquals("once for each kiosk", 1, device.cleared.size)
        kiosk.startTemporary(listOf("org.b", "own"), 5)
        runCurrent()
        assertEquals("with files", emptySet<String>(), device.suspended)
        kiosk.endTemporary()
        runCurrent()
        assertEquals(setOf("files"), device.suspended)
        kiosk.setPermanent(Kiosk(true, listOf("org.a", "files")))
        runCurrent()
        assertEquals("the school names the file app itself", emptySet<String>(), device.suspended)
        kiosk.setPermanent(Kiosk(true, listOf("org.a")))
        runCurrent()
        guard.open()
        assertEquals(emptySet<String>(), device.suspended)
    }

    @Test
    fun `the choice of pictures is known by its page`() {
        assertTrue(FileApp.isPictureChooser("com.android.providers.media.photopicker.PhotoPickerGetContentActivity"))
        assertTrue(FileApp.isPictureChooser("com.android.photopicker.PhotopickerGetContentActivity"))
        assertFalse("may this app delete the picture?", FileApp.isPictureChooser("com.android.providers.media.PermissionActivity"))
        assertFalse(FileApp.isPictureChooser("org.example.photopicker.Main"))
        assertFalse(FileApp.isPictureChooser(null))
    }

    @Test
    fun `nor Android's choice of pictures`() = runTest {
        val kiosk = kiosk()
        val guard = FileGuard(device, "own", { "files" }, { setOf("pictures") })
        backgroundScope.launch { guard.follow(kiosk.screen) }
        kiosk.setPermanent(Kiosk(true, listOf("org.a")))
        runCurrent()
        assertEquals(setOf("files", "pictures"), device.suspended)
        assertEquals(listOf("files", "pictures"), device.cleared)
        assertFalse(guard.gap.value)
        kiosk.setPermanent(null)
        runCurrent()
        assertEquals(emptySet<String>(), device.suspended)
        device.notSuspendable += "pictures"
        kiosk.setPermanent(Kiosk(true, listOf("org.a")))
        runCurrent()
        assertTrue(guard.gap.value)
    }

    @Test
    fun `apps that offer their files are strangers in an exam`() = runTest {
        val kiosk = kiosk()
        val guard = FileGuard(device, "own", { "files" }, givers = { setOf("own", "files", "org.a", "org.photos") })
        backgroundScope.launch { guard.follow(kiosk.screen) }
        runCurrent()
        assertEquals(emptySet<String>(), guard.strangers)
        kiosk.setPermanent(Kiosk(true, listOf("org.a")))
        runCurrent()
        assertEquals("the app of the exam may offer its own", setOf("files", "org.photos"), guard.strangers)
        kiosk.startTemporary(listOf("org.b"), 5)
        runCurrent()
        assertEquals("another list", setOf("files", "org.a", "org.photos"), guard.strangers)
        kiosk.startTemporary(listOf("org.b", "own"), 5)
        runCurrent()
        assertEquals("with files only Android's own dialog comes too", setOf("org.a", "org.photos"), guard.strangers)
        kiosk.stop()
        runCurrent()
        assertEquals(emptySet<String>(), guard.strangers)
    }

    @Test
    fun `the file app that the school's start screen pauses stays paused after an exam`() = runTest {
        val kiosk = kiosk()
        val guard = FileGuard(device, "own", { "files" }, { setOf("pictures") }, pausedElsewhere = { setOf("files") })
        device.suspended += "files"
        backgroundScope.launch { guard.follow(kiosk.screen) }
        kiosk.setPermanent(Kiosk(true, listOf("org.a")))
        runCurrent()
        assertEquals("the start screen must not let them go on meanwhile", setOf("files", "pictures"), guard.held)
        kiosk.setPermanent(null)
        runCurrent()
        assertEquals(setOf("files"), device.suspended)
        assertEquals(emptySet<String>(), guard.held)
    }

    @Test
    fun `a file app that is still stopped after a restart comes back`() = runTest {
        device.suspended += "files"
        backgroundScope.launch { FileGuard(device, "own", { "files" }).follow(kiosk().screen) }
        runCurrent()
        assertEquals(emptySet<String>(), device.suspended)
        assertEquals(emptyList<String>(), device.cleared)
    }

    @Test
    fun `a file app that cannot be stopped is told`() = runTest {
        val kiosk = kiosk()
        val guard = FileGuard(device, "own", { "files" })
        backgroundScope.launch { guard.follow(kiosk.screen) }
        runCurrent()
        assertTrue(guard.works(kiosk.screen.value))
        assertEquals("only tried", emptySet<String>(), device.suspended)
        device.notSuspendable += "files"
        assertFalse(guard.works(kiosk.screen.value))
        assertFalse("no exam, no gap", guard.gap.value)
        kiosk.setPermanent(Kiosk(true, listOf("org.a")))
        runCurrent()
        assertTrue(guard.gap.value)
        assertFalse(guard.works(kiosk.screen.value))
        kiosk.setPermanent(null)
        runCurrent()
        assertFalse(guard.gap.value)
        device.notSuspendable.clear()
        device.notClearable += "files"
        kiosk.setPermanent(Kiosk(true, listOf("org.a")))
        runCurrent()
        assertTrue("a window from before stays", guard.gap.value)
    }

    @Test
    fun `kiosk for one hour ends by itself`() = runTest {
        val kiosk = kiosk()
        kiosk.setPermanent(Kiosk(false, emptyList()))
        kiosk.startTemporary(listOf("org.a"), 60)
        runCurrent()
        advanceTimeBy(59 * 60_000L)
        assertEquals(setOf("org.a"), kiosk.screen.value.kiosk)

        // The app dies and comes back.
        val again = kiosk()
        again.setPermanent(Kiosk(false, emptyList()))
        assertEquals(setOf("org.a"), again.screen.value.kiosk)
        advanceTimeBy(61_000)
        assertNull(kiosk.screen.value.kiosk)
        assertNull(again.screen.value.kiosk)
        advanceUntilIdle()
    }

    @Test
    fun `kiosk for one hour ends with a restart and then the permanent one returns`() = runTest {
        kiosk().run {
            setPermanent(Kiosk(true, listOf("org.a")))
            startTemporary(listOf("org.b"), 60)
            assertEquals(setOf("org.b"), screen.value.kiosk)
        }
        boot++
        val next = kiosk()
        next.setPermanent(Kiosk(true, listOf("org.a")))
        assertEquals(setOf("org.a"), next.screen.value.kiosk)
    }

    @Test
    fun `the only app of a kiosk opens by itself, but once`() = runTest {
        val one = setOf("org.a")
        val kiosk = kiosk()
        kiosk.setPermanent(Kiosk(false, emptyList()))
        assertFalse("nothing without a kiosk", kiosk.opensByItself(one))
        kiosk.startTemporary(one.toList(), 60)
        assertTrue(kiosk.opensByItself(one))
        assertFalse("the app has crashed, or somebody pressed home", kiosk.opensByItself(one))
        kiosk.startTemporary(one.toList(), 30)
        assertFalse("sent again", kiosk.opensByItself(one))
        assertFalse("this app was restarted", kiosk().run { setPermanent(Kiosk(false, emptyList())); opensByItself(one) })

        kiosk.startTemporary(listOf("org.b"), 60)
        assertFalse("the page still knows the apps from before", kiosk.opensByItself(one))
        assertTrue("another app", kiosk.opensByItself(setOf("org.b")))
        kiosk.endTemporary()
        kiosk.startTemporary(listOf("org.b"), 60)
        assertTrue("a new kiosk", kiosk.opensByItself(setOf("org.b")))
        kiosk.forgetOpened()
        assertTrue("the next pupil", kiosk.opensByItself(setOf("org.b")))
        kiosk.stop()
    }

    @Test
    fun `the only app of a permanent kiosk opens after every start of the tablet`() = runTest {
        val permanent = Kiosk(true, listOf("org.a"))
        assertTrue(kiosk().run { setPermanent(permanent); opensByItself(setOf("org.a")) })
        assertFalse(kiosk().run { setPermanent(permanent); opensByItself(setOf("org.a")) })
        boot++
        assertTrue(kiosk().run { setPermanent(permanent); opensByItself(setOf("org.a")) })
        kiosk().stop()
    }

    @Test
    fun `a website can be the only thing in the kiosk`() = runTest {
        val kiosk = kiosk()
        kiosk.setPermanent(Kiosk(true, listOf("org.a"), listOf("https://anton.app/")))
        assertEquals(setOf("org.a", "https://anton.app/"), kiosk.screen.value.kiosk)
        assertEquals("Android gets packages only", setOf("own", "org.a"), device.lockTask.first)
        kiosk.setPermanent(Kiosk(true, emptyList(), listOf("https://anton.app/")))
        assertTrue(kiosk.screen.value.pinned)
        assertEquals(setOf("own"), device.lockTask.first)
        kiosk.startTemporary(listOf("https://school.example/"), 60)
        assertEquals("also after the app was started again", setOf("https://school.example/"), kiosk().apply { setPermanent(Kiosk()) }.screen.value.kiosk)
        kiosk.stop()
        advanceUntilIdle()
    }

    @Test
    fun `a kiosk with nothing that could be opened does not hold`() = runTest {
        val kiosk = kiosk()
        kiosk.setPermanent(Kiosk(true, listOf("com.missing"), listOf("https://unknown.example/")))
        assertNull(kiosk.screen.value.kiosk)
        assertFalse(kiosk.screen.value.pinned)
        kiosk.setPermanent(Kiosk(true, listOf("com.missing", "org.a")))
        assertTrue("as soon as one is there", kiosk.screen.value.pinned)
        kiosk.stop()
        advanceUntilIdle()
    }

    @Test
    fun `a kiosk without any installed app is refused`() = runTest {
        assertThrows(IllegalArgumentException::class.java) { kiosk().startTemporary(listOf("com.missing", "own"), 60) }
        assertThrows("no website of the school", IllegalArgumentException::class.java) { kiosk().startTemporary(listOf("https://unknown.example/"), 60) }
        assertThrows(IllegalArgumentException::class.java) { kiosk().startTemporary(listOf("org.a"), 0) }
        assertThrows(IllegalArgumentException::class.java) { kiosk().startTemporary(listOf("org.a"), 100_000) }
    }

    @Test
    fun `only allowed apps and clocks may notify pupils, teachers decide themselves`() {
        val android = """{"version": 1, "apps": [{"package": "org.chat", "source": "fdroid", "notifications": true}, {"package": "org.game", "source": "fdroid"}]}"""
        config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.ANDROID to android)
        val apps = listOf("org.chat", "org.game", "org.clock", "org.preinstalled")
        device.broken += "may_notify org.game" // one that fails does not stop the others
        policies.applyNotifications(config.settings()!!, apps, setOf("org.clock"))
        assertEquals(mapOf("org.chat" to true, "org.clock" to true, "org.preinstalled" to false), device.mayNotify)
        config.fill(ConfigFile.DEVICE to """{"version": 1, "room": "r1", "number": "01", "role": "teacher"}""", ConfigFile.ANDROID to android)
        device.mayNotify.clear()
        device.broken.clear()
        policies.applyNotifications(config.settings()!!, apps, setOf("org.clock"))
        assertEquals(apps.associateWith { null }, device.mayNotify)
    }
}
