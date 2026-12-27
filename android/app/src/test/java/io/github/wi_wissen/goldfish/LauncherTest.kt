package io.github.wi_wissen.goldfish

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.wi_wissen.goldfish.apps.Shortcut
import io.github.wi_wissen.goldfish.apps.Shortcuts
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.look.Look
import io.github.wi_wissen.goldfish.look.Pictures
import io.github.wi_wissen.goldfish.ui.DesktopScreen
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.LocalOrigin
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.StartScreen
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.StartTile
import io.github.wi_wissen.goldfish.ui.letters
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the start screen has from the Pixel Launcher, see docs/LAUNCHER.md. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w1280dp-h800dp-land-mdpi")
class LauncherTest {
    @get:Rule val compose = createComposeRule()
    private val samples = Samples(ApplicationProvider.getApplicationContext())
    private val pictures = Pictures(ApplicationProvider.getApplicationContext())

    private fun sign(letter: String, color: Int) = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).also {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = color
        Canvas(it).drawCircle(48f, 48f, 44f, paint)
        paint.color = Color.WHITE
        paint.textSize = 52f
        paint.textAlign = Paint.Align.CENTER
        Canvas(it).drawText(letter, 48f, 66f, paint)
    }

    private val start = StartState(
        deviceName = "r204-07", date = "Montag, 28. Dezember", files = true, settings = true, bookmarks = samples.pages,
        apps = samples.apps.map { app ->
            val own = if (app.label != "VLC") emptyList() else listOf("Video", "Audio", "Suche").map { Shortcut(app.packageName, it.lowercase(), it, sign(it.take(1), 0xFFE85E00.toInt())) }
            StartTile(app.packageName, app.label, samples.maker.of(app.packageName, app.icon), own)
        },
    )
    private val many = start.copy(
        first = 0,
        apps = ("Anton,Ärzte-App,Bettermarks,Chemie,Deutsch,Erde,Formeln,GeoGebra,Hören,Internet,Jahreszeiten,Karten,Lernen,Mathe,Noten,Orchester,Physik,Quiz,Rechnen,Scratch," +
            "Tabellen,Übung,Vokabeln,Wetter,Xylophon,Yoga,Zeichnen,Atlas,Biologie,Computer,Drama,Englisch,Farben,Geschichte,Hefte,Insekten,Jonglieren,Kunst,Lesen,Musik,Natur,1x1").split(",")
            .mapIndexed { at, it -> samples.tile(Samples.App(it, "org.example.$at", samples.old(Samples.Kind.entries[at % 4], it, Color.HSVToColor(floatArrayOf(at * 37f % 360, 0.6f, 0.65f))))) },
    )

    private val opened = mutableListOf<String>()
    private var origin: Rect? = null
    private var home by mutableStateOf(0)
    private lateinit var back: () -> Unit

    private fun live(state: StartState = start, helped: Boolean = false) = compose.setContent {
        val dispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
        back = { compose.runOnUiThread { dispatcher.onBackPressed() } }
        val actions = StartActions({ opened += it }, { opened += it }, openShortcut = { opened += "${it.packageName} ${it.id}" }, openSettings = { opened += it.name })
        GuppyTheme {
            CompositionLocalProvider(LocalOrigin provides { origin = it }) {
                StartScreen(state.copy(backdrop = pictures.backdrop(Look().picture, false)), actions, homePressed = home, helped = helped)
            }
        }
    }

    private fun save(name: String) = captureScreenRoboImage("build/outputs/screenshots/$name.png")

    private val search get() = compose.onNodeWithText("Apps suchen")

    private fun drag(vararg way: Float, then: () -> Unit = {}) {
        compose.onRoot().performTouchInput {
            down(Offset(600f, 500f))
            way.forEach { moveBy(Offset(0f, it / 10)); repeat(9) { _ -> moveBy(Offset(0f, it / 10), 40) } }
        }
        compose.waitForIdle()
        then()
        compose.onRoot().performTouchInput { advanceEventTime(500); up() }
        compose.waitForIdle()
    }

    @Test
    fun `all apps follow the finger and can be turned back`() {
        live()
        search.assertDoesNotExist()
        drag(-400f) {
            val top = search.getUnclippedBoundsInRoot().top
            assertTrue("half way up, at $top", top in 380.dp..520.dp)
            save("look-start-half")
        }
        search.assertIsDisplayed()
        home++
        compose.waitForIdle()
        search.assertDoesNotExist()
        drag(-400f, 350f)
        search.assertDoesNotExist()
        drag(-150f)
        search.assertDoesNotExist()
    }

    @Test
    fun `at the top of the list the finger closes them, and back does`() {
        live(many)
        drag(-450f)
        compose.onNodeWithText("Anton").assertIsDisplayed()
        drag(-300f) // the list
        search.assertIsDisplayed()
        compose.onNodeWithText("Anton").assertIsNotDisplayed()
        drag(300f)
        drag(290f)
        search.assertDoesNotExist()
        drag(-450f)
        back()
        compose.waitForIdle()
        search.assertDoesNotExist()
    }

    @Test
    fun `all apps are ready before the first swipe, and nobody notices`() {
        live(many)
        compose.mainClock.advanceTimeBy(2_000)
        search.assertDoesNotExist()
        compose.onNodeWithText("Deutsch").performClick() // that of the start screen
        assertEquals(1, opened.size)
        drag(-450f)
        search.performTextInput("wetter")
        home++
        compose.waitForIdle()
        search.assertDoesNotExist()
        drag(-450f)
        search.assertIsDisplayed() // empty again
    }

    @Test
    fun `the keyboard goes with the page`() {
        live()
        drag(-450f)
        search.performClick()
        compose.onNode(isFocused(), useUnmergedTree = true).assertExists()
        home++
        compose.waitForIdle()
        compose.onNode(isFocused(), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `enter opens the first hit`() {
        live()
        drag(-450f)
        search.performTextInput("wiki")
        compose.onNodeWithText("wiki").performImeAction()
        assertEquals(listOf("org.wikipedia"), opened)
    }

    @Test
    fun `the arrow is for whoever cannot swipe`() {
        live()
        compose.onNodeWithContentDescription("Alle Apps").assertDoesNotExist()
    }

    @Test
    fun `and opens the same`() {
        live(helped = true)
        compose.onNodeWithContentDescription("Alle Apps").performClick()
        search.assertIsDisplayed()
        save("look-start-all-apps-helped")
    }

    @Test
    @Config(qualifiers = "+qwerty")
    fun `a keyboard brings the arrow`() {
        compose.setContent { GuppyTheme { StartScreen(start, StartActions()) } }
        compose.onNodeWithContentDescription("Alle Apps").assertIsDisplayed()
    }

    @Test
    fun `a long press shows what an app itself offers`() {
        live()
        compose.onNodeWithText("Wikipedia").performTouchInput { longClick() }
        compose.onNodeWithText("Video").assertDoesNotExist()
        opened.clear()
        compose.onNodeWithText("VLC").performTouchInput { longClick() }
        compose.waitForIdle()
        save("look-start-shortcuts")
        compose.onNodeWithText("Audio").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Video").assertDoesNotExist()
        assertEquals(listOf("org.videolan.vlc audio"), opened)
        assertNotNull(origin)
        compose.onNodeWithText("VLC").performTouchInput { longClick() }
        home++
        compose.waitForIdle()
        compose.onNodeWithText("Video").assertDoesNotExist()
    }

    @Test
    fun `a long press on the empty screen leads to the background`() {
        live()
        home++ // somebody has pressed home before
        compose.waitForIdle()
        compose.onRoot().performTouchInput { longClick(Offset(700f, 300f)) }
        compose.waitForIdle()
        save("look-start-style")
        compose.onNodeWithText("Hintergrund und Stil").performClick()
        assertEquals(listOf("LOOK"), opened)
    }

    @Test
    fun `not in the kiosk`() {
        live(start.copy(kiosk = true, settings = false), helped = true)
        compose.onRoot().performTouchInput { longClick(Offset(700f, 300f)) }
        compose.onNodeWithText("Hintergrund und Stil").assertDoesNotExist()
        compose.onNodeWithContentDescription("Alle Apps").assertDoesNotExist()
    }

    @Test
    fun `the only app of a kiosk stands alone`() {
        val kiosk = start.copy(kiosk = true, settings = false, files = true, bookmarks = emptyList())
        live(kiosk.copy(apps = start.apps.take(1)))
        compose.onNodeWithText("Meine Dateien").assertDoesNotExist()
        compose.onNodeWithText(start.apps[0].label).assertExists()
    }

    @Test
    fun `an app grows out of its icon`() {
        live()
        compose.onNodeWithText("VLC").performClick()
        val icon = origin!!
        assertEquals(60f, icon.width, 0.5f)
        assertEquals(60f, icon.height, 0.5f)
    }

    private fun app(label: String) = samples.apps.first { it.label == label }.packageName

    private val layout = HomeLayout(
        dock = listOf(app("Kiwix"), "https://LernSax.example.org/"),
        pages = listOf(listOf(
            HomeEntry.Folder("Physik und Medien", listOf(app("phyphox"), app("VLC"), "org.example.not.here", app("Wikipedia"), "https://schulwebsite.example.org", app("LocalSend"))),
            HomeEntry.Item(app("AnkiDroid")),
            HomeEntry.Folder("Nichts davon ist hier", listOf("org.example.not.here")),
            HomeEntry.Item("https://nowhere.example.org"),
        )),
    )
    private val school = start.copy(home = layout)

    @Test
    fun `the school puts apps and folders where it likes`() {
        live(school)
        listOf("Meine Dateien", "Kiwix", "LernSax").forEach { compose.onNodeWithContentDescription(it).assertIsDisplayed() }
        listOf("Physik und Medien", "AnkiDroid", "Einstellungen").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText("Nichts davon ist hier").assertDoesNotExist()
        compose.onNodeWithText("VLC").assertDoesNotExist()
        save("look-home")
        drag(-450f)
        compose.onNodeWithText("VLC").assertIsDisplayed()
    }

    @Test
    fun `a folder opens in place`() {
        live(school)
        val folder = compose.onNodeWithContentDescription("Ordner Physik und Medien, 5 Einträge")
        folder.performClick()
        compose.waitForIdle()
        save("look-home-folder")
        compose.onNodeWithText("AnkiDroid").assertDoesNotExist() // TalkBack stays inside
        compose.onNodeWithText("Physik und Medien").assertIsDisplayed()
        compose.onNodeWithText("Schulwebsite").performClick()
        assertEquals(listOf("https://schulwebsite.example.org"), opened)
        back()
        compose.waitForIdle()
        compose.onNodeWithText("VLC").assertDoesNotExist()
        folder.performClick()
        compose.waitForIdle()
        compose.onNodeWithText("VLC").performTouchInput { longClick() }
        compose.onNodeWithText("Audio").performClick()
        assertEquals("org.videolan.vlc audio", opened.last())
        home++
        compose.waitForIdle()
        compose.onNodeWithText("VLC").assertDoesNotExist()
        folder.performClick()
        compose.waitForIdle()
        compose.onRoot().performTouchInput { click(Offset(1200f, 100f)) } // beside it
        compose.waitForIdle()
        compose.onNodeWithText("VLC").assertDoesNotExist()
        compose.onNodeWithText("AnkiDroid").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-land-night-mdpi")
    fun `a folder in the dark`() {
        compose.setContent { GuppyTheme(true) { StartScreen(school.copy(backdrop = pictures.backdrop(Look().picture, true)), StartActions(), helped = false) } }
        compose.onNodeWithText("Physik und Medien").performClick()
        compose.waitForIdle()
        save("look-home-folder-dark")
    }

    @Test
    @Config(qualifiers = "de-w600dp-h960dp-port-mdpi", fontScale = 2f)
    fun `a folder with large text`() {
        live(school)
        save("look-home-large-text")
        compose.onNodeWithText("Physik und Medien").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("phyphox").assertIsDisplayed()
        save("look-home-folder-large-text")
    }

    @Test
    fun `a full folder has pages`() {
        val all = many.apps.map { it.id }
        live(many.copy(home = HomeLayout(pages = listOf(listOf(HomeEntry.Folder("Alles", all))))))
        compose.onNodeWithText("Alles").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Anton").assertIsDisplayed()
        save("look-home-folder-pages")
        compose.onNodeWithText("Bettermarks").performTouchInput { swipeLeft(startX = 80f, endX = -180f) }
        compose.waitForIdle()
        compose.onNodeWithText("Anton").assertIsNotDisplayed()
        compose.onNodeWithText("Internet").assertIsDisplayed()
    }

    @Test
    fun `without all apps there is nothing but the start screen`() {
        live(school.copy(allApps = false), helped = true)
        compose.onNodeWithContentDescription("Alle Apps").assertDoesNotExist()
        drag(-450f)
        search.assertDoesNotExist()
        compose.onNodeWithText("AnkiDroid").assertIsDisplayed()
    }

    @Test
    fun `a teacher limits the tablet for a while`() {
        live(start.copy(kiosk = true, byTeacher = true, kioskUntil = "10:30", settings = false, files = false, bookmarks = emptyList(), apps = start.apps.take(3)))
        compose.onNodeWithText("Von der Lehrkraft eingeschränkt bis 10:30").assertIsDisplayed()
        save("look-home-limited")
        drag(-450f)
        search.assertDoesNotExist()
    }

    @Test
    fun `folders in the start menu of the desktop`() {
        compose.setContent { GuppyTheme { DesktopScreen(school.copy(desktop = true, time = "09:41"), StartActions({ opened += it }), menuOpen = true) } }
        compose.onNodeWithText("Kiwix").assertIsDisplayed()
        compose.onNodeWithText("Physik und Medien").assertIsDisplayed()
        save("desktop-menu-home")
        compose.onNodeWithText("Physik und Medien").performClick()
        compose.onNodeWithText("Kiwix").assertDoesNotExist()
        save("desktop-menu-folder")
        compose.onNodeWithText("phyphox").performClick()
        assertEquals(listOf(app("phyphox")), opened)
    }

    @Test
    fun `the letters at the side lead to their names`() {
        live(many)
        drag(-450f)
        compose.onNodeWithText("Zeichnen").assertDoesNotExist()
        compose.onRoot().performTouchInput { down(Offset(1088f, 760f)); moveBy(Offset(0f, 3f)) }
        compose.waitForIdle()
        compose.onNodeWithText("Zeichnen").assertIsDisplayed()
        save("look-start-letters")
        compose.onRoot().performTouchInput { up() }
        search.assertIsDisplayed()
    }

    @Test
    fun `an umlaut stands with its letter`() {
        assertEquals(listOf("#" to 0, "A" to 1, "B" to 4), letters(listOf("1x1", "Anton", "Ärzte", "atlas", "Bio"), Locale.GERMAN))
    }

    @Test
    fun `four shortcuts, two of them for what the app changes`() {
        fun chosen(vararg all: String) = Shortcuts.chosen(all.toList(), { it.startsWith("f") }, { it.drop(1).toInt() })
        assertEquals(listOf("f0", "f1", "d0", "d1"), chosen("f0", "f1", "f2", "f3", "d1", "d0", "d2"))
        assertEquals(listOf("f0", "f1", "f2", "d0"), chosen("f0", "f1", "f2", "f3", "d0"))
        assertEquals(listOf("d0", "d1", "d2", "d3"), chosen("d0", "d1", "d2", "d3", "d4"))
    }
}
