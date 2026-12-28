package io.github.wi_wissen.goldfish

import android.graphics.BitmapFactory
import com.materialkolor.hct.Hct
import com.materialkolor.score.Score
import kotlin.math.abs
import android.app.AppOpsManager
import android.os.Environment
import android.os.Process
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.test.core.app.ApplicationProvider
import io.github.wi_wissen.goldfish.config.Accent
import io.github.wi_wissen.goldfish.config.AccountLook
import io.github.wi_wissen.goldfish.config.Appearance
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.GuppyLook
import io.github.wi_wissen.goldfish.config.LookColor
import io.github.wi_wissen.goldfish.config.Style
import io.github.wi_wissen.goldfish.drives.DriveException
import io.github.wi_wissen.goldfish.drives.DriveProblem
import io.github.wi_wissen.goldfish.files.SignInAnswer
import io.github.wi_wissen.goldfish.look.Choice
import io.github.wi_wissen.goldfish.look.Ink
import io.github.wi_wissen.goldfish.look.Look
import io.github.wi_wissen.goldfish.look.LookController
import io.github.wi_wissen.goldfish.look.Picture
import io.github.wi_wissen.goldfish.look.Pictures
import io.github.wi_wissen.goldfish.look.Rgb
import io.github.wi_wissen.goldfish.look.Wallpapers
import io.github.wi_wissen.goldfish.look.rgb
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.ui.Schemes
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class)
class LookTest {
    private val app get() = ApplicationProvider.getApplicationContext<TestApp>()
    private val graph get() = app.graph
    private val own = "smb://srv/mia"

    private fun contrast(a: Color, b: Color): Float {
        val (x, y) = listOf(a.luminance(), b.luminance()).sorted()
        return (y + 0.05f) / (x + 0.05f)
    }

    private fun check(name: String, s: ColorScheme) {
        val surfaces = listOf(s.surface, s.surfaceContainerLowest, s.surfaceContainerLow, s.surfaceContainer, s.surfaceContainerHigh, s.surfaceContainerHighest)
        val pairs = listOf(
            "primary" to (s.onPrimary to s.primary), "primary container" to (s.onPrimaryContainer to s.primaryContainer),
            "secondary" to (s.onSecondary to s.secondary), "secondary container" to (s.onSecondaryContainer to s.secondaryContainer),
            "tertiary" to (s.onTertiary to s.tertiary), "tertiary container" to (s.onTertiaryContainer to s.tertiaryContainer),
            "error" to (s.onError to s.error), "error container" to (s.onErrorContainer to s.errorContainer),
            "inverse" to (s.inverseOnSurface to s.inverseSurface),
        ) + surfaces.flatMapIndexed { at, surface ->
            listOf("text on $at" to (s.onSurface to surface), "small text on $at" to (s.onSurfaceVariant to surface), "primary on $at" to (s.primary to surface))
        }
        for ((pair, colors) in pairs) assertTrue("$name, $pair: ${contrast(colors.first, colors.second)}", contrast(colors.first, colors.second) >= 4.5f)
    }

    @Test
    fun `every colour gives readable schemes`() {
        val seeds = Accent.entries.map { it.rgb } + listOf(0, 0xffffff, 0x808080, 0xffff00, 0x00ff00, 0x0000ff, 0xff00ff, 0x010101) +
            (0 until 360 step 20).map { android.graphics.Color.HSVToColor(floatArrayOf(it.toFloat(), 0.25f + it % 3 * 0.375f, 0.85f)) and 0xffffff }
        for (dark in listOf(false, true)) {
            check("Goldfish, dark $dark", Schemes.of(null, dark))
            for (seed in seeds) check("%06x, dark %s".format(seed, dark), Schemes.of(seed, dark))
        }
    }

    @Test
    fun `name and clock are readable on every picture`() {
        for (id in Wallpapers.IDS) for (dark in listOf(false, true)) {
            val backdrop = Pictures(app).backdrop(Picture.Collection(id), dark)
            assertNotNull(id, backdrop)
            assertTrue("$id: a veil of ${backdrop!!.ink} hides the picture", maxOf(backdrop.ink.head, backdrop.ink.labels) <= 0.6f)
        }
        val white = listOf(Rgb(0xffffff))
        val black = listOf(Rgb(0x000000))
        assertEquals(Ink(true, 0f, 0f), Ink.of(white, white))
        assertEquals(Ink(false, 0f, 0f), Ink.of(black, black))
        val ink = Ink.of(black, white + black)
        val text = if (ink.black) Color.Black else Color.White
        for (place in white + black) {
            val behind = place.under(if (ink.black) 1f else 0f, ink.labels)
            assertTrue(contrast(text, Color(behind.red, behind.green, behind.blue)) >= 4.5f)
        }
    }

    @Test
    fun `other apps take the chosen colour, not that of the photo`() {
        val pictures = Pictures(app)
        fun hue(rgb: Int) = Hct.fromInt(rgb or (0xff shl 24)).hue
        for (dark in listOf(false, true)) for (seed in Accent.entries.map { it.rgb } + listOf(0x1b2b4b, 0xf5821f, null)) {
            val color = BitmapFactory.decodeFile(pictures.colorFile(seed, dark)!!.path).getPixel(20, 20)
            // As Android does it, which falls back to its own blue if a colour is too grey.
            val found = Score.score(mapOf(color to 4096), 1, null, true).single()
            val off = abs((hue(found) - hue(seed ?: 0x1b2b4b) + 540) % 360 - 180)
            assertTrue("%06x dark=$dark: $off".format(seed ?: 0), off < 8)
        }
    }

    private fun wallpapers(count: Int): List<String> {
        val end = System.currentTimeMillis() + 15_000
        fun all() = app.device.calls.filter { it.startsWith("wallpaper") }
        while (all().size < count) {
            check(System.currentTimeMillis() < end) { all() }
            Thread.sleep(20)
        }
        return all()
    }

    @Test
    fun `a pupil's tablet has no lock screen, so Android only gets the colour, again if it did not follow`() {
        graph.state.finished = true
        setUp()
        graph.look.change { it.with(Accent.RED).withWallpaper("beach") }
        assertEquals(listOf("wallpaper color.png", "wallpaper color.png"), wallpapers(2))
    }

    @Test
    fun `nothing waits for Android's answer to a picture`() {
        graph.state.finished = true
        app.device.wallpaperUnanswered = true // it would come after 30 seconds
        setUp()
        val begin = System.currentTimeMillis()
        graph.look.change { it.with(Accent.RED) }
        wallpapers(1)
        graph.look.change { it.with(Accent.GREEN) }
        wallpapers(2)
        assertTrue("a newer choice", System.currentTimeMillis() - begin < 3_000)
        runBlocking { graph.look.resetWallpaper() }
        assertTrue("the reset", System.currentTimeMillis() - begin < 10_000)
    }

    @Test
    fun `the lock screen of a teacher tablet shows the photo`() {
        graph.state.finished = true
        graph.config.fill(ConfigFile.DEVICE to """{"version": 1, "room": "r204", "number": "00", "role": "teacher"}""")
        graph.look.start()
        graph.look.change { it.with(Accent.RED).withWallpaper("beach") }
        assertEquals(listOf("wallpaper wallpaper.webp LOCK", "wallpaper color.png HOME", "wallpaper color.png HOME"), wallpapers(3))
        graph.look.change { it.with(Accent.GREEN) }
        assertEquals("the photo is the same", "wallpaper color.png HOME", wallpapers(4)[3])
    }

    @Test
    fun `the pictures are there and every one gives a colour`() {
        val files = app.assets.list("wallpapers")!!.filter { it.endsWith(".webp") }.toSet()
        assertEquals((Wallpapers.IDS + Wallpapers.OWN.map { "$it-dark" } - Wallpapers.TONES - "${Wallpapers.TONES}-dark" - "${Wallpapers.DEFAULT}-dark").map { "$it.webp" }.toSet(), files)
        val pictures = Pictures(app)
        val seeds = Wallpapers.IDS.map { pictures.seed(Picture.Collection(it)) }
        assertTrue(seeds.none { it == null })
        assertTrue("they differ", seeds.toSet().size > 8)
    }

    @Test
    fun `guppy json wins, then goldfish json, then the school, then the default`() {
        val appearance = Appearance(Style.DARK, Accent.GREEN, "kitten")
        val school = Look.of(Choice(), appearance, null)
        assertEquals(Look(Style.DARK, LookColor.Seed(Accent.GREEN.rgb), Picture.Collection("kitten"), Accent.GREEN.rgb), school)
        val goldfish = Choice(AccountLook(style = Style.LIGHT, accent = Accent.TEAL, wallpaper = "beach"))
        assertEquals(Look(Style.LIGHT, LookColor.Seed(Accent.TEAL.rgb), Picture.Collection("beach"), Accent.TEAL.rgb), Look.of(goldfish, appearance, null))
        val both = goldfish.copy(guppy = GuppyLook("reef", LookColor.Seed(0x123456)))
        assertEquals(Look(Style.LIGHT, LookColor.Seed(0x123456), Picture.Collection("reef"), 0x123456), Look.of(both, appearance, null))
        assertEquals(school.picture, Look.of(Choice(AccountLook(wallpaper = "school")), appearance, null).picture)
        assertEquals(Look(), Look.of(Choice(), null, null))
        assertEquals("unknown to this version", Look(), Look.of(Choice(), Appearance(null, null, "northern-lights"), null))
    }

    @Test
    fun `what a computer can use goes into its file`() {
        val choice = Choice().with(LookColor.Seed(1)).withWallpaper("reef").with(Style.DARK)
        assertEquals(Choice(AccountLook(style = Style.DARK), GuppyLook("reef", LookColor.Seed(1))), choice)
        assertEquals(Choice(AccountLook(style = Style.DARK, accent = Accent.RED, wallpaper = "beach")), choice.with(Accent.RED).withWallpaper("beach"))
    }

    private fun setUp(goldfish: String? = null) {
        graph.config.fill(
            ConfigFile.DEVICE to DEVICE_JSON,
            ConfigFile.NETDRIVES to """{"version": 1, "services": [{"name": "S", "drives": [{"name": "Eigene", "url": "smb://srv/{user}", "personal": true}]}]}""",
        )
        goldfish?.let { app.server.files["$own/.goldfish.json"] = it.toByteArray() }
        graph.look.start()
    }

    private fun signIn() {
        assertEquals(SignInAnswer.Done, runBlocking { graph.files.signIn(graph.files.services[0], "mia", "right".toCharArray()) })
        graph.look.refresh()
    }

    private fun file(name: String) = app.server.files["$own/$name"]?.decodeToString()

    @Test
    fun `after a setup a choice arrives, also if the start screen was open all the time`() {
        graph.config.fill(ConfigFile.DEVICE to DEVICE_JSON)
        // The reset looks for the storage, and otherwise waits a while for it.
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode("android:manage_external_storage", Process.myUid(), app.packageName, AppOpsManager.MODE_ALLOWED)
        graph.state.finished = true
        graph.afterSetup()
        val end = System.currentTimeMillis() + 15_000
        while (graph.state.resetReport == null || graph.reset.status.value is ResetState.Running) {
            check(System.currentTimeMillis() < end) { "${graph.reset.status.value}" }
            Thread.sleep(20)
        }
        graph.look.change { it.withWallpaper("beach") }
        assertEquals(Picture.Collection("beach"), graph.look.current.value.picture)
    }

    @Test
    fun `a choice is stored on the own drive and nothing else is lost`() {
        setUp("""{"accent": "red", "mouse_speed": 0.5, "wallpaper": "northern-lights"}""")
        signIn()
        assertEquals(Accent.RED.rgb, graph.look.current.value.seed)
        graph.look.change { it.with(Style.DARK) }
        graph.look.change { it.withWallpaper("waves") }
        assertEquals(Picture.Collection("waves"), graph.look.current.value.picture)
        // A laptop writes in the meantime.
        app.server.files["$own/.goldfish.json"] = """{"accent": "red", "mouse_speed": -1.0, "wallpaper": "northern-lights"}""".toByteArray()
        assertTrue(runBlocking { graph.files.signOut() })
        assertEquals("{\n \"style\": \"dark\",\n \"accent\": \"red\",\n \"wallpaper\": \"northern-lights\",\n \"mouse_speed\": -1.0\n}\n", file(".goldfish.json"))
        assertEquals("{\n \"version\": 1,\n \"wallpaper\": \"waves\"\n}\n", file(".guppy.json"))
        graph.look.refresh()
        assertEquals("the next one does not see it", Look(), graph.look.current.value)
        assertNull(graph.state.look)
        signIn()
        assertEquals(Look(Style.DARK, LookColor.Seed(Accent.RED.rgb), Picture.Collection("waves"), Accent.RED.rgb), graph.look.current.value)
    }

    @Test
    fun `somebody else writes at the same moment`() {
        setUp("{}")
        signIn()
        var once = true
        app.server.beforeWrite = {
            if (once) app.server.files["$own/.goldfish.json"] = """{"layout": "dock"}""".toByteArray()
            once = false
        }
        graph.look.change { it.with(Accent.BLUE) }
        runBlocking { graph.look.flush(5_000) }
        assertEquals("{\n \"accent\": \"blue\",\n \"layout\": \"dock\"\n}\n", file(".goldfish.json"))
        assertNull("nothing for it", file(".guppy.json"))
    }

    @Test
    fun `a full drive is said and does no harm`() {
        setUp()
        signIn()
        app.server.beforeWrite = { throw DriveException(DriveProblem.DENIED) }
        graph.look.change { it.with(LookColor.Seed(0xff0000)) }
        runBlocking { graph.look.flush(5_000) }
        assertEquals(DriveProblem.DENIED, graph.look.problem.value)
        assertEquals(0xff0000, graph.look.current.value.seed)
    }

    @Test
    fun `hostile files change nothing`() {
        app.server.files["$own/.guppy.json"] = ByteArray(5_000_000) { '{'.code.toByte() }
        setUp("""{"style": {"a": [[[[]]]]}, "wallpaper": "../../data"}""")
        signIn()
        assertEquals(Look(), graph.look.current.value)
    }

    @Test
    fun `the choice of a guest ends with the reset`() {
        setUp()
        graph.look.change { it.with(Accent.PINK).withWallpaper("reef") }
        runBlocking { graph.look.flush(5_000) }
        val again = LookController(app, graph).apply { start() }
        assertEquals("the app may start again", Picture.Collection("reef"), again.current.value.picture)
        graph.look.forgetAll()
        assertEquals(Look(), graph.look.current.value)
        assertNull(graph.state.look)
    }

    @Test
    fun `the school presets icons in the colour, and a person changes it until the reset`() {
        graph.config.fill(ConfigFile.DEVICE to """{"version": 1, "room": "r204", "number": "07"}""", ConfigFile.ANDROID to """{"version": 1, "themed_icons": true}""")
        graph.look.start()
        assertTrue(graph.look.current.value.themedIcons)
        graph.look.change { it.withThemedIcons(false) }
        runBlocking { graph.look.flush(5_000) }
        assertFalse("also when the app starts again", LookController(app, graph).apply { start() }.current.value.themedIcons)
        graph.look.forgetAll()
        assertTrue(graph.look.current.value.themedIcons)
    }

    private fun night(on: Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (graph.state.night != on || graph.control.isNight != on || app.device.calls.lastOrNull { it.startsWith("night") } != "night $on") {
            check(System.currentTimeMillis() < end) { "night is ${graph.control.isNight}" }
            Thread.sleep(20)
        }
    }

    @Test
    fun `other apps are dark as long as the person is there`() {
        graph.state.finished = true
        setUp("""{"style": "dark"}""")
        night(false)
        signIn()
        night(true)
        assertTrue(runBlocking { graph.files.signOut() })
        graph.look.refresh()
        night(false)
    }

    @Test
    fun `all or nothing - without the right Guppy looks as the other apps do`() {
        graph.state.finished = true
        app.device.canSetNight = false
        setUp("""{"style": "dark"}""")
        signIn()
        assertEquals("the person wants dark", Style.LIGHT, graph.look.current.value.style)
        Thread.sleep(1_000)
        assertTrue(app.device.calls.none { it.startsWith("night") })
        app.device.isNight = true // by hand, before Guppy came
        graph.look.onAndroidChanged()
        assertEquals(Style.DARK, graph.look.current.value.style)
        app.device.isNight = false
        app.device.canSetNight = true // by cable, without a new setup
        graph.look.onAndroidChanged()
        assertEquals(Style.DARK, graph.look.current.value.style)
        night(true)
    }

    @Test
    fun `if Android refuses, nothing is half dark`() {
        graph.state.finished = true
        app.device.nightWorks = false
        setUp("""{"style": "dark"}""")
        signIn()
        val end = System.currentTimeMillis() + 10_000
        while (graph.look.current.value.style != Style.LIGHT && System.currentTimeMillis() < end) Thread.sleep(20)
        Thread.sleep(1_500)
        assertEquals("asked once", 1, app.device.calls.count { it == "night true" })
        assertEquals(Style.LIGHT, graph.look.current.value.style)
    }

    @Test
    fun `the reset puts back the dark theme a pupil has switched on in Android's bar`() {
        graph.state.finished = true
        setUp()
        night(false)
        app.device.isNight = true
        graph.look.onAndroidChanged()
        runBlocking { graph.look.resetWallpaper() }
        assertFalse(app.device.isNight)
    }

    @Test
    fun `Android's own switch counts on a teacher tablet`() {
        graph.state.finished = true
        graph.config.fill(ConfigFile.DEVICE to """{"version": 1, "room": "r204", "number": "00", "role": "teacher"}""")
        graph.look.start()
        night(false)
        app.device.isNight = true
        graph.look.onAndroidChanged()
        assertEquals(Style.DARK, graph.look.current.value.style)
        graph.look.onAndroidChanged()
        night(true)
    }

    @Test
    fun `a change that Android reports while Guppy switches is nobody's choice`() {
        graph.state.finished = true
        graph.config.fill(ConfigFile.DEVICE to """{"version": 1, "room": "r204", "number": "00", "role": "teacher"}""")
        graph.look.start()
        night(false)
        val reports = mutableListOf<Thread>()
        app.device.whileSwitching = {
            reports += thread { graph.look.onAndroidChanged() }
            Thread.sleep(300)
        }
        graph.look.change { it.with(Style.DARK) }
        night(true)
        reports.forEach(Thread::join)
        assertEquals(1, reports.size)
        assertEquals(Style.DARK, graph.look.current.value.style)
    }

    @Test
    fun `not on that of a pupil`() {
        graph.state.finished = true
        setUp()
        night(false)
        app.device.isNight = true
        graph.look.onAndroidChanged()
        assertEquals(Style.LIGHT, graph.look.current.value.style)
    }

    @Test
    fun `a teacher tablet is shared too, so its choice ends as well`() {
        graph.config.fill(ConfigFile.DEVICE to """{"version": 1, "room": "r204", "number": "00", "role": "teacher"}""")
        graph.look.start()
        graph.look.change { it.with(Accent.PINK) }
        runBlocking { graph.look.flush(5_000) }
        assertEquals(Accent.PINK.rgb, graph.look.current.value.seed)
        graph.look.forgetAll()
        assertEquals(Look(), graph.look.current.value)
    }
}
