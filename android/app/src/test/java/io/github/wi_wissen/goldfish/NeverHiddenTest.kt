package io.github.wi_wissen.goldfish

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.admin.NeverHidden
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class NeverHiddenTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val packages = shadowOf(context.packageManager)
    private val never = NeverHidden(context)

    private fun install(name: String, number: Int = 10_200, flag: Int = 0) = packages.installPackage(PackageInfo().apply {
        packageName = name
        applicationInfo = ApplicationInfo().apply { packageName = name; uid = number; flags = ApplicationInfo.FLAG_SYSTEM or flag }
    })

    private fun page(name: String, filter: IntentFilter) = ComponentName(name, "$name.Page").let {
        packages.addActivityIfNotPresent(it)
        packages.addIntentFilterForActivity(it, filter)
    }

    @Test
    fun `an app for the same may go, unless Android needs something in it`() {
        install("org.maker.clock")
        assertFalse("org.maker.clock" in never)

        install("org.maker.all")
        page("org.maker.all", IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT) })
        assertTrue("its start screen", "org.maker.all" in never)
        install("org.maker.settings")
        page("org.maker.settings", IntentFilter(Settings.ACTION_SETTINGS).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        assertTrue("its settings", "org.maker.settings" in never)
        install("org.maker.rights")
        page("org.maker.rights", IntentFilter("android.content.pm.action.REQUEST_PERMISSIONS").apply { addCategory(Intent.CATEGORY_DEFAULT) })
        assertTrue("the questions about rights", "org.maker.rights" in never)
        install("org.maker.installer")
        page("org.maker.installer", IntentFilter(Intent.ACTION_VIEW, "application/vnd.android.package-archive").apply { addCategory(Intent.CATEGORY_DEFAULT); addDataScheme("content") })
        assertTrue("installations", "org.maker.installer" in never)
        install("org.maker.keyboard")
        Settings.Secure.putString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD, "org.maker.keyboard/.Keys")
        assertTrue("the keyboard in use", "org.maker.keyboard" in never)
        install("org.maker.system", number = 1_000)
        install("org.maker.always", flag = ApplicationInfo.FLAG_PERSISTENT)
        for (name in listOf("org.maker.system", "org.maker.always", "com.android.settings", "com.android.systemui", context.packageName)) assertTrue(name, name in never)
        assertFalse("unknown", "org.maker.none" in never)
    }
}
