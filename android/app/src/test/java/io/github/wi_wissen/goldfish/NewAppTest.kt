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
        appears("Alt")
    }

    /** In the row at the bottom an icon has no name below it. */
    private fun there(label: String) = compose.onAllNodes(hasText(label) or hasContentDescription(label)).fetchSemanticsNodes().isNotEmpty()

    private fun appears(label: String) = compose.waitUntil(label, 10_000) { there(label) }

    @Test
    fun `without an arrangement it stands among the others`() {
        open("""{"version": 1, "apps": []}""")
        assertTrue(!there("Neu"))
        install("org.example.new", "Neu")
        appears("Neu")
    }

    @Test
    fun `without all apps it stands behind the last one`() {
        fun app(name: String) = """{"package": "$name", "source": "fdroid"}"""
        open("""{"version": 1, "apps": [${app("org.example.new")}], "home": {"pages": [["org.example.old"]], "all_apps": false}}""")
        install("org.example.other", "Fremd")
        install("org.example.new", "Neu")
        appears("Neu")
        fun left(label: String) = compose.onNode(hasText(label)).fetchSemanticsNode().boundsInRoot.left
        assertTrue(left("Alt") < left("Neu"))
        assertTrue("nobody has asked for it", !there("Fremd"))
    }

    @Test
    fun `with the arrangement of a school it is in all apps, and the pages stay as they are`() {
        open("""{"version": 1, "apps": [], "home": {"pages": [["org.example.old"]]}}""")
        install("org.example.new", "Neu")
        install("org.example.other", "Noch eins")
        compose.waitForIdle()
        assertTrue("not on the page", !there("Neu"))
        compose.onRoot().performTouchInput { swipeUp(startY = height * 0.6f, endY = height * 0.1f, durationMillis = 200) }
        appears("Neu")
        appears("Noch eins")
    }
}
