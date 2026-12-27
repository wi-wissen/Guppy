package io.github.wi_wissen.goldfish

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import io.github.wi_wissen.goldfish.controls.ControlsState
import io.github.wi_wissen.goldfish.controls.DeviceControls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ControlsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val device = FakeDevice()
    private val controls = DeviceControls(context, device)

    @Test
    fun `half the way on the slider is a quarter of the light, and the darkest is still readable`() {
        assertEquals(2, DeviceControls.value(0f))
        assertEquals(65, DeviceControls.value(0.5f))
        assertEquals(255, DeviceControls.value(1f))
        (0..255).forEach { value -> assertEquals(maxOf(value, 2), DeviceControls.value(DeviceControls.seen(value))) }
    }

    @Test
    fun `the state follows the volume and the brightness`() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        var seen = ControlsState()
        scope.launch { controls.state.collect { seen = it } }
        val audio = context.getSystemService(AudioManager::class.java)
        controls.setSound(3)
        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 255)
        context.sendBroadcast(Intent("android.media.VOLUME_CHANGED_ACTION")) // Robolectric does not
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(3, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertEquals(3, seen.sound)
        assertEquals(1f, seen.brightness)
        controls.setRotates(false)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(false, seen.rotates)
        controls.forget()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("back for the next person", true, seen.rotates)
        scope.cancel()
    }

    @Test
    fun `a refused change breaks nothing`() {
        controls.setBrightness(1f)
        assertTrue("brightness value 255" in device.calls)
        device.broken += "brightness value 2"
        controls.setBrightness(0f) // refused, and nothing breaks
    }
}
