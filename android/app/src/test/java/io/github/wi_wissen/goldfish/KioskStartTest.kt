package io.github.wi_wissen.goldfish

import android.app.ActivityManager
import android.content.Intent
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.kiosk.keepPupilHeld
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class)
class KioskStartTest {
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private val graph = app.graph

    /** How often the home screen was brought to the front. */
    private fun homes() = generateSequence { shadowOf(app).nextStartedActivity }.count { Intent.CATEGORY_HOME in it.categories.orEmpty() }

    @Test
    fun `the home screen comes to the front until it holds the pupil`() = runTest {
        val android = shadowOf(app.getSystemService(ActivityManager::class.java))
        Settings.Secure.putInt(app.contentResolver, "user_setup_complete", 0)
        val job = backgroundScope.launch { graph.keepPupilHeld() }
        advanceTimeBy(5_000)
        assertEquals("nothing holds anybody", 0, homes())
        graph.kiosk.setScreenLocked(true)
        advanceTimeBy(5_000)
        assertEquals("Android's assistant is not pushed aside", 0, homes())
        Settings.Secure.putInt(app.contentResolver, "user_setup_complete", 1)
        advanceTimeBy(3_100)
        assertEquals("an app is in front again and again", 3, homes())
        android.setLockTaskModeState(ActivityManager.LOCK_TASK_MODE_LOCKED)
        advanceTimeBy(5_000)
        assertEquals("then it is enough", 0, homes())
        android.setLockTaskModeState(ActivityManager.LOCK_TASK_MODE_NONE)
        graph.kiosk.setScreenLocked(false)
        advanceTimeBy(5_000)
        assertEquals(0, homes())
        job.cancel()
    }
}
