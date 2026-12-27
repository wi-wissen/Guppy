package io.github.wi_wissen.goldfish

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.config.Accent
import io.github.wi_wissen.goldfish.config.LookColor
import io.github.wi_wissen.goldfish.config.Style
import io.github.wi_wissen.goldfish.controls.ControlsState
import io.github.wi_wissen.goldfish.look.Choice
import io.github.wi_wissen.goldfish.look.Look
import io.github.wi_wissen.goldfish.look.Pictures
import io.github.wi_wissen.goldfish.ui.Aids
import io.github.wi_wissen.goldfish.ui.AppearancePane
import io.github.wi_wissen.goldfish.ui.AppearanceState
import io.github.wi_wissen.goldfish.ui.ControlsActions
import io.github.wi_wissen.goldfish.ui.ControlsPane
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.SettingsActions
import io.github.wi_wissen.goldfish.ui.SettingsScreen
import io.github.wi_wissen.goldfish.ui.SettingsSection
import io.github.wi_wissen.goldfish.ui.SettingsState
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.StartScreen
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.StartTile
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val LANDSCAPE = "de-w1280dp-h800dp-land-mdpi"
private const val LANDSCAPE_DARK = "de-w1280dp-h800dp-land-night-mdpi"
private const val PORTRAIT = "de-w600dp-h960dp-port-mdpi"
private const val PORTRAIT_DARK = "de-w600dp-h960dp-port-night-mdpi"

private val SETTINGS = SettingsState(
    files = true, user = "mia.muster", desktop = true, deviceName = "r204-07", room = "r204", model = "samsung SM-X210", version = "0.1.0", androidVersion = "16",
    controls = ControlsState(sound = 6, brightness = 0.7f, rotates = true, wifi = ControlsState.Wifi.INTERNET, battery = 82, charging = true),
)

/** The start screen and "Darstellung" as a person sees them after a choice. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = LANDSCAPE)
class LookScreenshotTest {
    @get:Rule val compose = createComposeRule()
    private val pictures = Pictures(ApplicationProvider.getApplicationContext())

    private fun tile(label: String, color: Int): StartTile {
        val bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val canvas = Canvas(bitmap)
        canvas.drawCircle(96f, 96f, 92f, paint.apply { this.color = color })
        canvas.drawText(label.take(1), 96f, 130f, paint.apply { this.color = -1; textSize = 96f; textAlign = Paint.Align.CENTER })
        return StartTile("org.example.${label.lowercase()}", label, bitmap.asImageBitmap())
    }

    private val start = StartState(
        deviceName = "r204-07", time = "09:41", date = "Montag, 28. Dezember", files = true, desktop = true, settings = true,
        apps = listOf(
            tile("LocalSend", 0xFF009688.toInt()), tile("Chrome", 0xFF3B78E7.toInt()), tile("GeoGebra", 0xFF6557D2.toInt()),
            tile("Collabora Office", 0xFF5C2983.toInt()), tile("Kamera", 0xFF455A64.toInt()), tile("Rechner", 0xFF2E7D32.toInt()),
        ),
        bookmarks = listOf(StartTile("https://a", "Schulwebsite", null), StartTile("https://b", "LernSax", null)),
    )

    private fun looks(choice: Choice) = Look.of(choice, null, null).let { if (it.color == LookColor.Picture) it.copy(seed = pictures.seed(it.picture)) else it }

    @Composable
    private fun Themed(look: Look, content: @Composable (Boolean) -> Unit) {
        val dark = look.style?.let { it == Style.DARK } ?: isSystemInDarkTheme()
        GuppyTheme(dark, look.seed) { content(dark) }
    }

    private fun save(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/screenshots/$name.png")
    }

    private fun startShot(name: String, choice: Choice, state: StartState = start) {
        val look = looks(choice)
        compose.setContent { Themed(look) { dark -> StartScreen(state.copy(backdrop = pictures.backdrop(look.picture, dark, look.seed)), StartActions()) } }
        save(name)
    }

    private var choice by mutableStateOf(Choice())
    private var aids by mutableStateOf<Aids?>(null)

    private fun page(first: Choice = Choice()) {
        choice = first
        compose.setContent {
            val look = looks(choice)
            Themed(look) { dark ->
                SettingsScreen(SETTINGS, SettingsActions(), start = SettingsSection.LOOK) {
                    AppearancePane(
                        AppearanceState(choice, look, null, R.string.look_lasts_person, pictures.backdrop(look.picture, dark, look.seed), aids),
                        thumbnail = { picture, dark -> pictures.thumbnail(picture, dark, look.seed) },
                        setAids = { aids = it },
                    ) { choice = it(choice) }
                }
            }
        }
    }

    private val teal = Choice().with(Accent.TEAL).withWallpaper("reef")

    @Test fun start() = startShot("look-start", Choice())

    @Test @Config(qualifiers = LANDSCAPE_DARK)
    fun startDark() = startShot("look-start-dark", Choice(), start.copy(user = "mia.muster", blocks = setOf(Block.INTERNET)))

    @Test @Config(qualifiers = PORTRAIT)
    fun startPortrait() = startShot("look-start-teal-portrait", teal, start.copy(user = "mia.muster"))

    @Test @Config(qualifiers = PORTRAIT_DARK)
    fun startPortraitDark() = startShot("look-start-teal-portrait-dark", teal)

    @Test fun startAllApps() = openedShot("look-start-all-apps") { StartScreen(it, StartActions(), allAppsOpen = true) }

    @Test fun startQuick() = openedShot("look-start-quick") { StartScreen(it, StartActions(), quickOpen = true) }

    @Test @Config(qualifiers = PORTRAIT_DARK, fontScale = 2f)
    fun startQuickLargeText() = openedShot("look-start-quick-large-text") { StartScreen(it, StartActions(), quickOpen = true) }

    private fun openedShot(name: String, content: @Composable (StartState) -> Unit) {
        compose.setContent { Themed(Look()) { dark -> content(start.copy(user = "mia.muster", controls = SETTINGS.controls, ownQuickSettings = true, backdrop = pictures.backdrop(Look().picture, dark))) } }
        save(name)
    }

    private val opened = mutableListOf<String>()
    private var home by mutableStateOf(0)

    private fun live(state: StartState = start) = compose.setContent {
        GuppyTheme {
            StartScreen(
                state,
                StartActions({ opened += it }, { opened += it }, files = { opened += "files" }, settings = { opened += "settings" }, openSettings = { opened += it.name }, signOut = { opened += "sign out" }, androidShade = { opened += "Android" }),
                homePressed = home,
            )
        }
    }

    private fun swipe(up: Boolean) {
        compose.onRoot().performTouchInput { if (up) swipeUp(height * 0.6f, height * 0.3f) else swipeDown(height * 0.3f, height * 0.6f) }
        compose.waitForIdle()
    }

    @Test
    fun `swiping up shows all apps, and the search finds pages and settings too`() {
        live()
        compose.onNodeWithText("Apps suchen").assertDoesNotExist()
        swipe(up = true)
        compose.onNodeWithText("Apps suchen").performTextInput("hell")
        compose.onNodeWithText("Ton und Helligkeit").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Apps suchen").assertDoesNotExist()
        compose.onNodeWithContentDescription("Alle Apps").performClick()
        compose.onNodeWithText("Apps suchen").performTextInput("lern")
        compose.onAllNodesWithText("LernSax").onLast().performClick()
        assertEquals(listOf("CONTROLS", "https://b"), opened)
        swipe(up = true)
        compose.onNodeWithText("Apps suchen").assertExists()
        home++
        compose.waitForIdle()
        compose.onNodeWithText("Apps suchen").assertDoesNotExist()
    }

    @Test
    fun `swiping down opens the quick settings that hold`() {
        live(start.copy(user = "mia.muster", ownQuickSettings = true))
        swipe(up = false)
        compose.onNodeWithContentDescription("Helligkeit").assertExists()
        compose.onNodeWithText("Dunkles Design").assertExists()
        compose.onNodeWithText("Abmelden").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Dunkles Design").assertDoesNotExist()
        assertEquals(listOf("sign out"), opened)
    }

    @Test
    fun `where Android's own are open, those come`() {
        live()
        swipe(up = false)
        assertEquals(listOf("Android"), opened)
        compose.onNodeWithText("Dunkles Design").assertDoesNotExist()
    }

    @Test
    fun `a kiosk has neither`() {
        live(start.copy(kiosk = true, settings = false, ownQuickSettings = true))
        swipe(up = true)
        swipe(up = false)
        compose.onNodeWithText("Apps suchen").assertDoesNotExist()
        compose.onNodeWithContentDescription("Alle Apps").assertDoesNotExist()
        compose.onNodeWithText("Dunkles Design").assertDoesNotExist()
        assertEquals(emptyList<String>(), opened)
        compose.onNodeWithText("Chrome").assertExists()
    }

    @Test
    fun `the dock has names for TalkBack and follows the school`() {
        live(start.copy(classroom = true, teacher = true, first = 0, browser = "org.example.chrome"))
        listOf("Klassenraum", "Meine Dateien", "Chrome", "LocalSend", "GeoGebra").forEach { compose.onNodeWithContentDescription(it).assertIsDisplayed() }
        compose.onNodeWithText("Chrome").assertDoesNotExist()
        compose.onNodeWithText("Kamera").assertExists()
    }

    @Test fun startFromAPhoto() = startShot("look-start-photo", Choice().with(LookColor.Picture).withWallpaper("jellyfish"))

    @Test fun appearance() { page(teal); save("look-appearance-teal") }

    @Test @Config(qualifiers = LANDSCAPE_DARK)
    fun appearanceDark() { page(); save("look-appearance-dark") }

    @Test @Config(qualifiers = PORTRAIT)
    fun appearancePortrait() { page(Choice().with(LookColor.Seed(0x7b3fc4)).withWallpaper("bubbles")); save("look-appearance-own-portrait") }

    @Test @Config(qualifiers = PORTRAIT, fontScale = 2f)
    fun largeText() { page(); save("look-appearance-large-text") }

    @Test @Config(qualifiers = PORTRAIT, fontScale = 2f)
    fun startLargeText() = startShot("look-start-large-text", Choice(), start.copy(user = "mia.muster"))

    @Test
    fun reading() {
        page()
        compose.onNodeWithText("Lesbarkeit").assertDoesNotExist()
        aids = Aids()
        compose.onNodeWithText("Vergrößern durch dreimaliges Tippen").performScrollTo().performClick()
        assertEquals(Aids(1f, true), aids)
        compose.onNodeWithContentDescription("Schriftgröße").performSemanticsAction(SemanticsActions.SetProgress) { it(4f) }
        compose.waitForIdle()
        assertEquals(Aids(1.5f, true), aids)
        save("look-appearance-reading")
    }

    private fun settings(name: String, section: SettingsSection?, dark: Boolean = false) {
        compose.setContent { GuppyTheme(dark) { SettingsScreen(SETTINGS, SettingsActions(), start = section) { } } }
        save(name)
    }

    @Test @Config(qualifiers = PORTRAIT)
    fun settingsPortrait() = settings("settings-portrait", null)

    @Test fun settingsAbout() = settings("settings-about", SettingsSection.ABOUT)

    @Test fun settingsAccountDark() = settings("settings-account-dark", SettingsSection.ACCOUNT, dark = true)

    @Test fun controls() = settings("settings-controls", SettingsSection.CONTROLS)

    @Test @Config(qualifiers = PORTRAIT_DARK, fontScale = 2f)
    fun controlsLargeText() = settings("settings-controls-large-text", SettingsSection.CONTROLS, dark = true)

    @Test
    fun `setting sound, brightness and rotation`() {
        val set = mutableListOf<Any>()
        var state by mutableStateOf(SETTINGS.controls)
        val actions = ControlsActions({ set += it; state = state.copy(sound = it) }, { set += it }, { set += it })
        compose.setContent { GuppyTheme { ControlsPane(state, actions) } }
        compose.onNodeWithContentDescription("Ton").performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        compose.onNodeWithContentDescription("Helligkeit").performSemanticsAction(SemanticsActions.SetProgress) { it(0.25f) }
        compose.onNodeWithText("Automatisch drehen").performClick()
        assertEquals(listOf<Any>(0, 0.25f, false), set)
        compose.onNodeWithText("Verbunden").assertExists()
        state = ControlsState(sound = null, wifi = null)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Ton").assertDoesNotExist()
        compose.onNodeWithText("Automatisch drehen").assertDoesNotExist()
        compose.onNodeWithText("Nicht verbunden").assertExists()
    }

    @Test @Config(qualifiers = PORTRAIT, fontScale = 2f)
    fun settingsLargeText() = settings("settings-large-text", null)

    @Test @Config(qualifiers = PORTRAIT)
    fun `the list leads to each page and back`() {
        val opened = mutableListOf<String>()
        val actions = SettingsActions({ opened += "close" }, { opened += "files" }, { opened += "sign out" }, { opened += "desktop" }, { opened += "reset" }, { opened += "admin" })
        compose.setContent { GuppyTheme { SettingsScreen(SETTINGS, actions) { Text("look") } } }
        compose.onNodeWithText("Darstellung").performClick()
        compose.onNodeWithText("look").assertExists()
        compose.onNodeWithContentDescription("Einstellungen").performClick()
        compose.onNodeWithText("look").assertDoesNotExist()
        compose.onNodeWithText("Zurücksetzen").performClick()
        compose.onAllNodes(hasText("Zurücksetzen") and hasClickAction()).onLast().performClick()
        assertEquals("it asks first", emptyList<String>(), opened)
        compose.onNodeWithText("Tablet zurücksetzen?").assertExists()
        compose.onAllNodes(hasText("Zurücksetzen") and hasClickAction()).onLast().performClick()
        compose.onNodeWithContentDescription("Einstellungen").performClick()
        compose.onNodeWithText("Konto").performClick()
        compose.onNodeWithText("Abmelden").performClick()
        compose.onNodeWithContentDescription("Einstellungen").performClick()
        compose.onNodeWithText("Geräte-Einrichtung").performClick()
        compose.onNodeWithContentDescription("Schließen").performClick()
        assertEquals(listOf("reset", "sign out", "admin", "close"), opened)
    }

    /** More than fit on a page. */
    @Test
    fun pages() {
        val many = (1..60).map { tile("App $it", android.graphics.Color.HSVToColor(floatArrayOf(it * 37f % 360, 0.6f, 0.75f))) }
        var signIns = 0
        compose.setContent { Themed(Look()) { StartScreen(start.copy(apps = many, backdrop = pictures.backdrop(Look().picture, false)), StartActions(files = { signIns++ })) } }
        compose.onNodeWithContentDescription("App 1").assertIsDisplayed()
        compose.onNodeWithText("App 5").assertIsDisplayed()
        compose.onNodeWithText("Einstellungen").assertIsDisplayed()
        save("look-start-pages")
        compose.onNodeWithText("App 5").performTouchInput { swipeLeft(startX = 700f, endX = -100f) }
        compose.waitForIdle()
        compose.onNodeWithText("App 5").assertIsNotDisplayed()
        compose.onNodeWithText("Gast", substring = true).performClick()
        assertEquals("the name leads to the sign-in", 1, signIns)
    }

    @Test
    fun choosing() {
        page()
        compose.onNodeWithText("Dunkel").performClick()
        assertEquals(Style.DARK, choice.account.style)
        compose.onNodeWithContentDescription("Lila").performScrollTo().performClick()
        assertEquals(Accent.PURPLE, choice.account.accent)
        compose.onNodeWithContentDescription("Lila").assertIsSelected()
        compose.onNodeWithContentDescription("Aus dem Bild").performClick()
        assertEquals("the computers keep their colour", Accent.PURPLE, choice.account.accent)
        assertEquals(LookColor.Picture, choice.guppy.color)
        compose.onNodeWithText("Wellen").performScrollTo().performClick()
        assertEquals("waves", choice.guppy.wallpaper)
        compose.onNodeWithText("Strand").performScrollTo().performClick()
        assertEquals("beach" to null, choice.account.wallpaper to choice.guppy.wallpaper)
        compose.onNodeWithContentDescription("Vorgabe").performScrollTo().performClick()
        assertEquals(null, choice.color)
        compose.onNodeWithText("Automatisch").performScrollTo().performClick()
        assertEquals(null, choice.account.style)
    }
}
