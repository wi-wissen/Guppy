package io.github.wi_wissen.goldfish

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.apps.AppCatalog
import io.github.wi_wissen.goldfish.apps.StandardApps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** "Alle Apps" lists all apps. */
@RunWith(AndroidJUnit4::class)
class AppCatalogTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var named = emptySet<String>()
    private val catalog = AppCatalog(context, { "com.android.documentsui" }) { named }

    private fun install(name: String, system: Boolean = false, home: Boolean = false) {
        val packages = shadowOf(context.packageManager)
        packages.installPackage(
            PackageInfo().apply {
                packageName = name
                applicationInfo = ApplicationInfo().apply { packageName = name; nonLocalizedLabel = name; flags = ApplicationInfo.FLAG_INSTALLED or if (system) ApplicationInfo.FLAG_SYSTEM else 0 }
            },
        )
        val component = ComponentName(name, "$name.Main")
        packages.addActivityIfNotPresent(component).exported = true
        for (category in listOfNotNull(Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_HOME.takeIf { home })) {
            packages.addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(category); addCategory(Intent.CATEGORY_DEFAULT) })
        }
    }

    private fun shown() = catalog.startApps(emptyList(), only = false).map { it.packageName }.toSet()

    @Test
    fun `all apps, also the ones of the maker beside ours, and the reset empties them`() {
        val apps = setOf("org.fossify.gallery", "com.google.android.apps.photos", "com.google.android.deskclock", "com.google.android.keep", "org.example.new")
        apps.forEach { install(it, system = it.startsWith("com.google")) }
        assertEquals(apps, shown())
        assertTrue(catalog.emptiedPackages().containsAll(apps))
    }

    @Test
    fun `the app for YouTube counts as a browser for the web filter, and only for it`() {
        assertTrue(catalog.onTheWeb().isEmpty())
        listOf(StandardApps.LIBRETUBE, "org.example.new").forEach { install(it) }
        assertEquals(listOf(StandardApps.LIBRETUBE), catalog.onTheWeb())
        assertTrue("it is not hidden as a strange browser is", catalog.browsers().isEmpty())
    }

    @Test
    fun `what is left out, unless the school names it`() {
        listOf("com.android.settings", "com.android.vending", "com.android.stk", "com.android.documentsui", "com.google.android.inputmethod.latin").forEach { install(it, system = true) }
        install("org.example.keyboard")
        install("org.example.launcher", home = true)
        val keyboards = listOf("com.google.android.inputmethod.latin", "org.example.keyboard").map { InputMethodInfo(it, "$it.Service", it, null) }
        shadowOf(context.getSystemService(InputMethodManager::class.java)).setEnabledInputMethodInfoList(keyboards)
        assertEquals("a keyboard that somebody installed is an app like any other", setOf("org.example.keyboard"), shown())
        named = setOf("com.google.android.inputmethod.latin", "org.example.launcher", "com.android.settings", "https://example.org/")
        assertEquals("the settings never", setOf("org.example.keyboard", "com.google.android.inputmethod.latin", "org.example.launcher"), shown())
    }
}
