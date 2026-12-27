package io.github.wi_wissen.goldfish

import android.view.KeyEvent
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.config.ConfigFile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class)
class FilesActivityTest {
    private val graph = ApplicationProvider.getApplicationContext<TestApp>().graph

    @Test
    fun `only a touch or a key ends the offer to sign in`() {
        graph.config.fill(
            ConfigFile.DEVICE to DEVICE_JSON,
            ConfigFile.NETDRIVES to """{"version": 1, "services": [{"name": "School", "drives": [{"name": "Home", "url": "dav://10.0.0.2/", "personal": true}]}]}""",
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
}
