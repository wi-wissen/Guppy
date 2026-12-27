package io.github.wi_wissen.goldfish

import android.content.ComponentName
import android.content.Context
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.desktop.DesktopState
import io.github.wi_wissen.goldfish.projector.Projector
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class ProjectorTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val packages = shadowOf(context.packageManager)
    private val desktop = MutableStateFlow(DesktopState())
    private var offered = true
    private val projector = Projector(context, MainScope(), desktop) { offered }

    private fun install(name: String, activity: String, open: Boolean = true) {
        val app = ApplicationInfo().apply { packageName = name; enabled = true }
        packages.installPackage(PackageInfo().apply { packageName = name; applicationInfo = app })
        packages.addOrUpdateActivity(ActivityInfo().apply { packageName = name; this.name = activity; exported = open; enabled = true; applicationInfo = app })
    }

    private val samsung = Projector.SAMSUNG

    @Test
    fun `nothing is offered where the tablet cannot do it`() {
        assertFalse(projector.isAvailable)
        assertNull(projector.page())
        assertFalse(projector.openChoice())
        install(samsung.packageName, samsung.className)
        packages.setSystemFeature(PackageManager.FEATURE_WIFI_DIRECT, false)
        assertFalse("without Wi-Fi Direct", projector.isAvailable)
        packages.setSystemFeature(PackageManager.FEATURE_WIFI_DIRECT, true)
        assertTrue(projector.isAvailable)
        offered = false
        assertFalse("on a pupil tablet, or while something is locked", projector.isAvailable)
    }

    @Test
    fun `opens Samsung's choice, otherwise Android's page`() {
        val settings = ComponentName("com.android.settings", "com.android.settings.Cast")
        install(settings.packageName, settings.className)
        packages.addIntentFilterForActivity(settings, IntentFilter(Settings.ACTION_CAST_SETTINGS).apply { addCategory("android.intent.category.DEFAULT") })
        install(samsung.packageName, samsung.className, open = false)
        assertEquals("one that only the system may open", Settings.ACTION_CAST_SETTINGS, projector.page()!!.action)
        install(samsung.packageName, samsung.className)
        assertEquals(samsung, projector.page()!!.component)
    }
}
