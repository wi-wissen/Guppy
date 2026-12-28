package io.github.wi_wissen.goldfish

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import androidx.test.core.app.ApplicationProvider
import io.github.wi_wissen.goldfish.capture.CaptureService
import io.github.wi_wissen.goldfish.capture.monitors
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MonitorsTest {
    @Test
    fun `the recording of the screen is no monitor`() {
        val displays = ApplicationProvider.getApplicationContext<Context>().getSystemService(DisplayManager::class.java)
        fun add(name: String) = displays.createVirtualDisplay(name, 1280, 720, 160, null, DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION)
        add(CaptureService.DISPLAY_NAME)
        assertEquals("Android lists it", 1, displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).size)
        assertEquals(emptyList<Display>(), displays.monitors())
        add("HDMI")
        assertEquals(listOf("HDMI"), displays.monitors().map { it.name })
    }
}
