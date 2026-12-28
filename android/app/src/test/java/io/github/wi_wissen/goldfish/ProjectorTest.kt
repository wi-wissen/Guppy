package io.github.wi_wissen.goldfish

import android.content.ComponentName
import android.content.Context
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.admin.SettingsGuard
import io.github.wi_wissen.goldfish.projector.OnePage
import io.github.wi_wissen.goldfish.projector.Projector
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class ProjectorTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val packages = shadowOf(context.packageManager)
    private val monitor = MutableStateFlow(false)
    private var offered = true
    private var teacher = false
    private val page = ComponentName("com.android.settings", "com.android.settings.Settings\$WifiDisplaySettingsActivity")
    private val guard = SettingsGuard(FakeDevice(), { page.packageName }, { true })
    private val memory = object : OnePage.Memory {
        override var isOpen = false
        override fun wakeIn(ms: Long?) = Unit
    }
    private val pages = OnePage(MainScope(), guard, { page.packageName }, { teacher }, emptyFlow(), {}, memory) { 0 }
    private val projector = Projector(context, MainScope(), monitor, { offered }, pages)

    private fun install(name: String, activity: String, open: Boolean = true) {
        val app = ApplicationInfo().apply { packageName = name; enabled = true }
        packages.installPackage(PackageInfo().apply { packageName = name; applicationInfo = app })
        packages.addOrUpdateActivity(ActivityInfo().apply { packageName = name; this.name = activity; exported = open; enabled = true; applicationInfo = app })
    }

    private val samsung = Projector.SAMSUNG

    private fun android() {
        install(page.packageName, page.className)
        packages.addIntentFilterForActivity(page, IntentFilter(Settings.ACTION_CAST_SETTINGS).apply { addCategory("android.intent.category.DEFAULT") })
    }

    @Test
    fun `offered on every maker's tablet that has a page`() {
        assertFalse(projector.isAvailable)
        assertEquals(Projector.State.NO_PAGE, projector.state)
        assertFalse(projector.openChoice())
        android()
        assertTrue("without a sign of Miracast: it may be Google Cast", projector.isAvailable)
        offered = false
        assertFalse("nobody with a teacher's rights, or something is locked", projector.isAvailable || projector.openChoice())
        assertEquals("the tablet itself could", Projector.State.READY, projector.state)
    }

    @Test
    fun `opens Samsung's choice, otherwise Android's page`() {
        android()
        install(samsung.packageName, samsung.className, open = false)
        assertEquals("one that only the system may open", Settings.ACTION_CAST_SETTINGS, projector.page()!!.first.action)
        install(samsung.packageName, samsung.className)
        assertEquals(samsung, projector.page()!!.first.component)
    }

    @Test
    fun `while Android's settings are closed, only for a teacher`() {
        android()
        guard.close()
        assertEquals(Projector.State.READY, projector.state)
        assertFalse(projector.isAvailable || projector.openChoice() || guard.onePage)
        teacher = true
        assertTrue(projector.isAvailable && projector.openChoice() && guard.onePage)
        assertTrue(guard.isOnPage(page.className))
        guard.closePage()
        teacher = false
        install(samsung.packageName, samsung.className)
        assertTrue("an app of its own", projector.isAvailable && projector.openChoice())
        assertFalse(guard.onePage)
    }
}
