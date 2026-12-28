package io.github.wi_wissen.goldfish

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.admin.AppSettings
import io.github.wi_wissen.goldfish.admin.StandardAppRules
import io.github.wi_wissen.goldfish.admin.named
import io.github.wi_wissen.goldfish.apps.StandardApps
import io.github.wi_wissen.goldfish.config.AndroidApp
import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.config.AppSet
import io.github.wi_wissen.goldfish.config.AppSource
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.config.StandardApp
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.config.Kiosk
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class StandardAppsTest {
    private val state = LocalState(ApplicationProvider.getApplicationContext<Context>())
    private val device = FakeDevice().apply { installed = mutableSetOf(PHOTOS, CLOCK, CALCULATOR) }
    private var android = StandardApps.resolve(AndroidConfig())
    private var pupil = true
    private var kiosk: Set<String>? = null
    private var mayHide = true
    private val ofAndroid = mutableSetOf(PHOTOS, CLOCK, CALCULATOR)
    private val rules = StandardAppRules(
        device, state, { StandardAppRules.Rules(pupil, android, kiosk) }, { it in device.installed && it !in device.hidden }, { it in ofAndroid },
    ) { mayHide }

    private fun names(android: AndroidConfig) = StandardApps.resolve(android).apps.map { it.packageName }

    @Test
    fun `every tablet has the standard list, and the school changes or replaces it`() {
        val all = names(AndroidConfig())
        assertEquals("one app for each", StandardApp.entries.size, all.distinct().size)
        assertEquals(AppSettings.BRAVE, all.first())
        assertEquals(all - "org.fossify.musicplayer", names(AndroidConfig(remove = setOf(StandardApp.MUSIC))))
        val own = AndroidApp("org.fossify.math", AppSource.SchoolServer, "ab".repeat(32))
        val changed = StandardApps.resolve(AndroidConfig(add = listOf(AndroidApp("org.example.app", AppSource.FDroid, null), own))).apps
        assertEquals("the school's own first", listOf("org.example.app", "org.fossify.math", AppSettings.BRAVE), changed.take(3).map { it.packageName })
        assertEquals("its entry wins", own, changed.single { it.packageName == "org.fossify.math" })
        assertEquals(listOf("org.example.app"), names(AndroidConfig(apps = changed.take(1), wholeList = true)))
        assertEquals("a list may be empty", emptyList<String>(), names(AndroidConfig(wholeList = true)))
        assertTrue(StandardApps.resolve(AndroidConfig()).apps.all { it.signer!!.matches(Regex("[0-9a-f]{64}")) && !it.notifications })
    }

    @Test
    fun `Brave is the one of the example`() {
        val text = File("../../shared/config-fixtures/valid/android-brave.json").readBytes()
        val example = (GoldfishConfig.parse(ConfigFile.ANDROID, text).getOrNull() as AndroidConfig).apps.single { it.packageName == AppSettings.BRAVE }
        val ours = StandardApps.resolve(AndroidConfig()).apps.first()
        assertEquals(example.signer, ours.signer)
        assertEquals(example.settings, ours.settings)
        assertTrue("$ours", (ours.source as AppSource.Https).url.startsWith((example.source as AppSource.Https).url.substringBefore("Brave")))
    }

    @Test
    fun `an app of the tablet goes as soon as ours is there`() = runTest {
        rules.apply()
        assertTrue("nothing hides before that", device.hidden.isEmpty() && device.openers.isEmpty())
        device.installed += GALLERY
        rules.apply()
        assertEquals(setOf(PHOTOS), device.hidden)
        assertEquals("nothing of a pupil waits in it", listOf(PHOTOS), device.cleared)
        assertEquals(setOf(GALLERY), device.openers.keys)
        assertEquals(true, device.given[GALLERY]!!["android.permission.READ_MEDIA_IMAGES"])
        rules.apply()
        assertEquals("only once", 1, device.cleared.size)

        android = StandardApps.resolve(AndroidConfig(remove = setOf(StandardApp.GALLERY)))
        rules.apply()
        assertTrue("back with the decision", device.hidden.isEmpty() && state.hiddenTwins.isEmpty() && device.openers.isEmpty())
    }

    @Test
    fun `what the school or a teacher names stays`() = runTest {
        device.installed += listOf(GALLERY, "org.fossify.clock", "org.fossify.math")
        rules.apply()
        assertEquals(setOf(PHOTOS, CLOCK, CALCULATOR), device.hidden)
        val all = android
        for (named in listOf(
            all.copy(apps = all.apps + AndroidApp(CALCULATOR, AppSource.FDroid, null)),
            all.copy(kiosk = Kiosk(false, listOf(CALCULATOR))),
            all.copy(home = HomeLayout(dock = listOf(CALCULATOR))),
            all.copy(appSets = listOf(AppSet("Mathe", listOf(CALCULATOR)))),
        )) {
            android = named
            assertTrue("also a browser, see AppGraph.browserRules", CALCULATOR in named.named)
            rules.apply()
            assertEquals(setOf(PHOTOS, CLOCK), device.hidden)
            android = all
            rules.apply()
            assertEquals(setOf(PHOTOS, CLOCK, CALCULATOR), device.hidden)
        }
        kiosk = setOf(CALCULATOR)
        rules.apply()
        assertEquals("a teacher's kiosk", setOf(PHOTOS, CLOCK), device.hidden)
    }

    @Test
    fun `what Android needs itself is neither hidden nor emptied`() = runTest {
        device.installed += listOf(GALLERY, "org.fossify.clock")
        device.needed += PHOTOS // as if a maker had put its start screen into it
        rules.apply(covered = true)
        assertEquals(setOf(CLOCK), device.hidden)
        assertEquals(listOf(CLOCK), device.cleared)
        assertEquals(setOf(CLOCK), state.hiddenTwins)
    }

    @Test
    fun `in a kiosk only its own apps open files`() = runTest {
        device.installed += listOf(GALLERY, "org.fossify.camera")
        kiosk = setOf("org.example.exam", "org.fossify.camera")
        rules.apply()
        assertEquals(setOf("org.fossify.camera"), device.openers.keys)
        kiosk = null
        rules.apply()
        assertEquals(setOf(GALLERY, "org.fossify.camera"), device.openers.keys)
    }

    @Test
    fun `a teacher sees the same and loses nothing`() = runTest {
        device.installed += GALLERY
        pupil = false
        rules.apply()
        assertEquals(setOf(PHOTOS), device.hidden)
        assertEquals(setOf(GALLERY), device.openers.keys)
        assertEquals("what is in the hidden app stays", emptyList<String>(), device.cleared)
    }

    @Test
    fun `not hidden while somebody may use it, nor what was installed later`() = runTest {
        device.installed += GALLERY
        mayHide = false
        rules.apply()
        assertTrue(device.hidden.isEmpty() && state.hiddenTwins.isEmpty() && device.cleared.isEmpty())
        assertEquals("ours is ready at once", setOf(GALLERY), device.openers.keys)
        rules.apply(covered = true)
        assertEquals("with the next reset", setOf(PHOTOS), device.hidden)
        device.hidden.clear()
        state.hiddenTwins = emptySet()
        mayHide = true
        ofAndroid -= PHOTOS
        rules.apply()
        assertTrue(device.hidden.isEmpty())
    }

    @Test
    fun `everything is as before when the tablet is given back`() = runTest {
        device.installed += GALLERY
        rules.apply()
        rules.clear()
        assertTrue(device.hidden.isEmpty() && state.hiddenTwins.isEmpty() && device.openers.isEmpty())
        assertTrue(device.given[GALLERY]!!.values.all { it == null })
    }

    @Test
    fun `an app that Android does not hide stays without harm`() = runTest {
        device.installed += GALLERY
        device.broken += "hidden true"
        rules.apply()
        assertEquals(emptySet<String>(), device.hidden)
        assertEquals(setOf(GALLERY), device.openers.keys)
    }

    private companion object {
        const val GALLERY = "org.fossify.gallery"
        const val PHOTOS = "com.google.android.apps.photos"
        const val CLOCK = "com.google.android.deskclock"
        const val CALCULATOR = "com.google.android.calculator"
    }
}
