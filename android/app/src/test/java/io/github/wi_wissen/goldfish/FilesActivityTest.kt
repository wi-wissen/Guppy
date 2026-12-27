package io.github.wi_wissen.goldfish

import android.content.Intent
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.config.ConfigFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class)
class FilesActivityTest {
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
