package io.github.wi_wissen.goldfish

import android.Manifest
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.Kiosk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class)
class FilesActivityTest {
    /**
     * Pages are drawn by this rule. Without it Compose draws with one dispatcher for all tests of the process, and Robolectric
     * empties its queue between two tests: if something was still waiting there, no page of a later test is drawn again.
     */
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private val graph = app.graph

    @Test
    fun `a class locked at the start gets the sign-in after the lock`() {
        graph.config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.NETDRIVES to DRIVES)
        graph.state.finished = true
        graph.state.lastResetBoot = graph.bootCount()
        graph.kiosk.setScreenLocked(true)
        graph.newSession.value = true
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        Robolectric.buildActivity(HomeActivity::class.java, home).setup()
        val looper = shadowOf(Looper.getMainLooper())
        looper.idleFor(Duration.ofSeconds(2))
        assertNull("nothing covers the lock page", shadowOf(app).nextStartedActivity)
        assertTrue(graph.newSession.value)

        graph.kiosk.setScreenLocked(false)
        looper.idleFor(Duration.ofMillis(100))
        graph.kiosk.setScreenLocked(true) // at the worst moment
        looper.idleFor(Duration.ofSeconds(2))
        assertNull(shadowOf(app).nextStartedActivity)

        graph.kiosk.setScreenLocked(false)
        looper.idleFor(Duration.ofSeconds(2))
        assertEquals(FilesActivity::class.java.name, shadowOf(app).nextStartedActivity?.component?.className)
    }

    @Test
    fun `the tablet knows whether somebody is in an app, without the accessibility service`() {
        graph.config.fill(ConfigFile.DEVICE to DEVICE_JSON)
        graph.state.finished = true
        graph.state.lastResetBoot = graph.bootCount()
        graph.onProcessStart()
        fun isUsed() = kotlinx.coroutines.runBlocking { graph.isAppInUse() }
        val home = Robolectric.buildActivity(HomeActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        assertFalse(isUsed())
        home.pause()
        assertTrue("another app is in front", isUsed())
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).turnScreenOn(false)
        assertFalse("nobody looks", isUsed())
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).turnScreenOn(true)
        home.resume()
        assertFalse(isUsed())
    }

    @Test
    fun `whoever is signed in already is not offered the sign-in again`() {
        graph.config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.NETDRIVES to DRIVES)
        graph.state.finished = true
        graph.state.lastResetBoot = graph.bootCount()
        graph.newSession.value = true
        val answer = kotlinx.coroutines.runBlocking { graph.files.signIn(graph.files.services[0], "mia", "right".toCharArray()) }
        assertEquals(io.github.wi_wissen.goldfish.files.SignInAnswer.Done, answer)
        Robolectric.buildActivity(HomeActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertNull("it would come over the page opened meanwhile", shadowOf(app).nextStartedActivity)
        assertFalse(graph.newSession.value)
    }

    /** An app that can show a drive. Only the one of Android has the permission. */
    private fun install(name: String, permission: Boolean) {
        val packages = shadowOf(app.packageManager)
        packages.installPackage(
            PackageInfo().apply {
                packageName = name
                applicationInfo = ApplicationInfo().apply { packageName = name; flags = ApplicationInfo.FLAG_INSTALLED }
                if (permission) {
                    requestedPermissions = arrayOf(Manifest.permission.MANAGE_DOCUMENTS)
                    requestedPermissionsFlags = intArrayOf(PackageInfo.REQUESTED_PERMISSION_GRANTED)
                }
            },
        )
        val component = ComponentName(name, "$name.Files")
        packages.addActivityIfNotPresent(component).exported = true
        packages.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_VIEW).apply { addCategory(Intent.CATEGORY_DEFAULT); addDataType("vnd.android.document/root") },
        )
    }

    @Test
    fun `a drive opens in the file app of Android and nowhere else`() {
        graph.config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.NETDRIVES to DRIVES)
        install("org.example.files", permission = false)
        assertNull("installed by somebody", graph.fileApp.packageName)
        assertFalse(graph.fileApp.openDrive("0"))
        assertNull(shadowOf(app).nextStartedActivity)

        install("com.android.documentsui", permission = true)
        assertEquals("com.android.documentsui", graph.fileApp.packageName)
        assertTrue(graph.fileApp.openDrive("1"))
        val started = shadowOf(app).nextStartedActivity
        assertEquals("com.android.documentsui", started.component!!.packageName)
        assertEquals("content://io.github.wi_wissen.goldfish.files/root/1", started.dataString)
        assertTrue("a window of the person before must not come back", started.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0)
        assertTrue(graph.fileApp.openTablet())
        assertEquals("content://com.android.externalstorage.documents/root/primary", shadowOf(app).nextStartedActivity.dataString)

        shadowOf(app.getSystemService(ActivityManager::class.java)).setLockTaskModeState(ActivityManager.LOCK_TASK_MODE_LOCKED)
        assertFalse("a kiosk without it", graph.fileApp.openDrive("0"))
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `a kiosk without files closes the page and opens none`() {
        install("org.example.geo", permission = false) // a kiosk of nothing is none
        graph.config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.NETDRIVES to DRIVES)
        val open = Robolectric.buildActivity(FilesActivity::class.java).setup()
        assertFalse(open.get().isFinishing)
        graph.kiosk.setPermanent(Kiosk(true, listOf(app.packageName, "org.example.geo")))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(open.get().isFinishing)
        graph.kiosk.setAsking(true)
        graph.kiosk.setPermanent(Kiosk(true, listOf("org.example.geo")))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("somebody has to sign in again", open.get().isFinishing)
        graph.kiosk.setAsking(false)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(open.get().isFinishing)
        assertTrue("from the share menu of the allowed app", Robolectric.buildActivity(SaveActivity::class.java, Intent(Intent.ACTION_SEND)).setup().get().isFinishing)
    }

    @Test
    fun `after a lost sign-in nobody gets to the apps without signing in`() {
        graph.config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.NETDRIVES to DRIVES)
        graph.state.finished = true
        graph.state.lastResetBoot = graph.bootCount()
        val service = graph.files.services[0]
        fun signIn() = kotlinx.coroutines.runBlocking { graph.files.signIn(service, "mia", "right".toCharArray()) }
        fun wait(what: String, condition: () -> Boolean) {
            val end = System.nanoTime() + 30_000_000_000 // the start screen has to load first, on a busy computer
            while (!condition()) {
                assertTrue(what, System.nanoTime() < end)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                compose.waitForIdle()
                Thread.sleep(10)
            }
        }
        assertEquals(io.github.wi_wissen.goldfish.files.SignInAnswer.Done, signIn())
        Robolectric.buildActivity(HomeActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        graph.blocks.set(io.github.wi_wissen.goldfish.classroom.Block.DRIVES, true, null)
        wait("signed out by the teacher") { graph.files.cutOff.value }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertFalse("the lesson goes on", graph.kiosk.screen.value.asking)
        graph.blocks.set(io.github.wi_wissen.goldfish.classroom.Block.DRIVES, false, null)
        wait("then only Guppy itself is open") { graph.kiosk.screen.value.run { asking && pinned } }
        assertEquals(io.github.wi_wissen.goldfish.files.SignInAnswer.Done, signIn())
        wait("the same person goes on") { !graph.kiosk.screen.value.pinned }
    }

    @Test
    fun `only a touch or a key ends the offer to sign in`() {
        graph.config.fill(
            ConfigFile.DEVICE to DEVICE_JSON,
            ConfigFile.NETDRIVES to DRIVES,
        )
        graph.newSession.value = true
        val page = Robolectric.buildActivity(FilesActivity::class.java).setup()
        assertFalse(page.get().isFinishing)
        page.userLeaving()
        assertTrue("Android put another page in front", graph.newSession.value)

        val touch = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 20f, 400f, 0)
        page.get().dispatchTouchEvent(touch)
        assertFalse(graph.newSession.value)
        graph.newSession.value = true
        page.get().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB))
        assertFalse(graph.newSession.value)
    }

    private companion object {
        const val DRIVES = """{"version": 1, "services": [{"name": "School", "drives": [{"name": "Home", "url": "dav://10.0.0.2/", "personal": true}]}]}"""
    }
}
