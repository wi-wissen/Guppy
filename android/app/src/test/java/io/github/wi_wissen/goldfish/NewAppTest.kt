package io.github.wi_wissen.goldfish

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import io.github.wi_wissen.goldfish.config.ConfigFile
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What Guppy installs appears by itself, while the start screen is open. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w1280dp-h800dp-land-mdpi", application = TestApp::class)
class NewAppTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<TestApp>()

    /** Android tells it as for every app. */
    private fun install(name: String, label: String) {
        val packages = shadowOf(app.packageManager)
        packages.installPackage(
            PackageInfo().apply {
                packageName = name
                applicationInfo = ApplicationInfo().apply { packageName = name; flags = ApplicationInfo.FLAG_INSTALLED; nonLocalizedLabel = label }
            },
        )
        val component = ComponentName(name, "$name.Main")
        packages.addActivityIfNotPresent(component).exported = true
        packages.addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER); addCategory(Intent.CATEGORY_DEFAULT) })
        app.sendBroadcast(Intent(Intent.ACTION_PACKAGE_ADDED, Uri.parse("package:$name")))
    }

    private fun open(android: String) {
        app.graph.config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.ANDROID to android)
        app.graph.state.finished = true
        app.graph.state.lastResetBoot = app.graph.bootCount()
        install("org.example.old", "Alt")
        Robolectric.buildActivity(HomeActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
    }

    /** In the row at the bottom an icon has no name below it. */
    private fun there(label: String) = compose.onAllNodes(hasText(label) or hasContentDescription(label)).fetchSemanticsNodes().isNotEmpty()

    private fun appears(label: String) = compose.waitUntil(label, 10_000) { there(label) }

    private fun allApps() {
        compose.waitForIdle()
        compose.onRoot().performTouchInput { swipeUp(startY = height * 0.6f, endY = height * 0.1f, durationMillis = 200) }
        appears("Apps suchen")
    }

    private val school = """{"version": 1, "apps": [], "home": {"pages": [["org.example.old"]]}}"""

    @Test
    fun `it is in all apps at once, and not on the start screen of the school`() {
        open(school)
        appears("Alt")
        install("org.example.new", "Neu")
        compose.waitForIdle()
        assertTrue("nobody has put it there", !there("Neu"))
        allApps()
        appears("Neu")
        install("org.example.other", "Noch eins")
        appears("Noch eins")
    }

    @Test
    fun `nor on the one of Guppy`() {
        open("""{"version": 1, "apps": [{"package": "org.example.new", "source": "fdroid"}]}""")
        install("com.android.camera2", "Kamera")
        install("org.example.new", "Neu")
        appears("Kamera")
        assertTrue("an app of the school's list neither", !there("Neu") && !there("Alt"))
        allApps()
        listOf("Neu", "Alt").forEach(::appears)
    }
}
