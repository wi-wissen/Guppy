package io.github.wi_wissen.goldfish

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.admin.AppSettings
import io.github.wi_wissen.goldfish.admin.StandardAppRules
import io.github.wi_wissen.goldfish.apps.StandardApps
import io.github.wi_wissen.goldfish.config.AndroidApp
import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.config.AppSource
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.config.StandardApp
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class StandardAppsTest {
    private val device = FakeDevice().apply { installed = mutableSetOf(PHOTOS) }
    private var android = StandardApps.resolve(AndroidConfig())
    private var kiosk: Set<String>? = null
    private var genuine = true
    private val rules = StandardAppRules(device, { StandardAppRules.Rules(android, kiosk) }, { it in device.installed }) { genuine }

    private fun names(android: AndroidConfig) = StandardApps.resolve(android).apps.map { it.packageName }

    @Test
    fun `every tablet has the standard list, and the school changes or replaces it`() {
        val all = names(AndroidConfig())
        assertEquals("one app for each but those on request", StandardApp.entries.size - 1, all.distinct().size)
        assertEquals("on request, after the others", all + "dev.daijro.honeydew", names(AndroidConfig(extra = setOf(StandardApp.MUSIC_STUDIO))))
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
    fun `the large ones come later, the studios as releases of GitHub`() {
        val (animation, painting, video, music) = StandardApps.resolve(AndroidConfig(extra = setOf(StandardApp.MUSIC_STUDIO))).apps.takeLast(4)
        assertEquals("dev.daijro.honeydew", music.packageName)
        assertEquals(setOf(painting.packageName, music.packageName), StandardApps.large)
        assertEquals(AppSource.GitHubRelease("daijro/honeydew", "honeydew-android-{version}-arm.apk"), music.source)
        assertTrue("${animation.source}", (animation.source as AppSource.GitHubRelease).file.startsWith("tooncraft-{version}-android-"))
        assertTrue("${painting.source}", (painting.source as AppSource.GitHubRelease).file.startsWith("procraft-{version}-android-"))
        assertEquals(AppSource.GitHubRelease("bearcraft-studios/capcraft-android", "capcraft-android-{version}.apk"), video.source)
    }

    @Test
    fun `LibreTube comes from F-Droid and asks for nothing`() {
        val facts = StandardApps.of(StandardApp.YOUTUBE)
        assertEquals(StandardApps.LIBRETUBE, facts.packageName)
        assertEquals(AppSource.FDroid, facts.source)
        assertTrue(facts.rights.isEmpty() && facts.ownRights.isEmpty() && facts.opens.isEmpty())
    }

    @Test
    fun `ours open the files, and the app of the tablet for the same stays`() = runTest {
        rules.apply()
        assertTrue(device.openers.isEmpty())
        device.installed += GALLERY
        rules.apply()
        assertEquals(setOf(GALLERY), device.openers.keys)
        assertEquals(true, device.given[GALLERY]!!["android.permission.READ_MEDIA_IMAGES"])
        assertTrue("neither hidden nor emptied", device.hidden.isEmpty() && device.cleared.isEmpty())
        android = StandardApps.resolve(AndroidConfig(remove = setOf(StandardApp.GALLERY)))
        rules.apply()
        assertTrue(device.openers.isEmpty())
    }

    @Test
    fun `the right for albums is only for the gallery of the standard list`() = runTest {
        val special = setOf("android.permission.MANAGE_MEDIA", "android.permission.MANAGE_EXTERNAL_STORAGE")
        fun has() = device.given.mapValues { (_, rights) -> rights.filter { it.key in special && it.value == true }.keys }.filterValues { it.isNotEmpty() }
        device.installed += StandardApps.packages + "org.example.gallery"
        android = StandardApps.resolve(AndroidConfig(add = listOf(AndroidApp("org.example.gallery", AppSource.FDroid, null))))
        rules.apply()
        assertEquals(setOf(GALLERY), has().keys)
        assertEquals("one of the two", 1, has().getValue(GALLERY).size)
        genuine = false // the school lists another app of this name
        rules.apply()
        assertTrue(has().isEmpty())
        assertEquals("the others as before", true, device.given[GALLERY]!!["android.permission.READ_MEDIA_IMAGES"])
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
    fun `everything is as before when the tablet is given back`() = runTest {
        device.installed += GALLERY
        rules.apply()
        rules.clear()
        assertTrue(device.openers.isEmpty())
        assertTrue(device.given[GALLERY]!!.values.all { it == null })
    }

    private companion object {
        const val GALLERY = "org.fossify.gallery"
        const val PHOTOS = "com.google.android.apps.photos"
    }
}
