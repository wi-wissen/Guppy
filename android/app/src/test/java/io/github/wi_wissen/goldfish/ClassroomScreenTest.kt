package io.github.wi_wissen.goldfish

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.IntSize
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.wi_wissen.goldfish.classroom.Restriction
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.ClassroomDevice
import io.github.wi_wissen.goldfish.classroom.ClassroomState
import io.github.wi_wissen.goldfish.classroom.Connection
import io.github.wi_wissen.goldfish.classroom.Feature
import io.github.wi_wissen.goldfish.classroom.Frame
import io.github.wi_wissen.goldfish.classroom.Gap
import io.github.wi_wissen.goldfish.classroom.KIOSK_ICON_SIZE
import io.github.wi_wissen.goldfish.classroom.KioskApp
import io.github.wi_wissen.goldfish.classroom.KioskOffers
import io.github.wi_wissen.goldfish.classroom.KioskPage
import io.github.wi_wissen.goldfish.classroom.KnownDevice
import io.github.wi_wissen.goldfish.classroom.Mark
import io.github.wi_wissen.goldfish.classroom.PictureState
import io.github.wi_wissen.goldfish.classroom.RemoteView
import io.github.wi_wissen.goldfish.classroom.RoomSwitch
import io.github.wi_wissen.goldfish.classroom.Sign
import io.github.wi_wissen.goldfish.classroom.SwitchState
import io.github.wi_wissen.goldfish.classroom.TeacherController
import io.github.wi_wissen.goldfish.classroom.ViewMode
import io.github.wi_wissen.goldfish.classroom.WebfilterSettings
import io.github.wi_wissen.goldfish.classroom.toBitmap
import io.github.wi_wissen.goldfish.ui.ClassroomActions
import io.github.wi_wissen.goldfish.ui.ClassroomScreen
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.Keys
import io.github.wi_wissen.goldfish.ui.KioskDialog
import io.github.wi_wissen.goldfish.ui.LargeView
import io.github.wi_wissen.goldfish.ui.LargeViewActions
import io.github.wi_wissen.goldfish.ui.LargeViewState
import io.github.wi_wissen.goldfish.ui.WebfilterDialog
import io.github.wi_wissen.goldfish.ui.toPicture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w1280dp-h800dp-land-mdpi")
class ClassroomScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun desktop(color: Int, width: Int = 480, height: Int = 300) = Frame(
        IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            when {
                y > height - 20 -> 0xFF1B2B4B.toInt()
                x in width / 6..width * 5 / 6 && y in height / 8..height * 3 / 4 -> if (y < height / 8 + 14) 0xFFDDE3EE.toInt() else -1
                else -> color
            }
        },
        width, height,
    )

    private val pictures = listOf(0xFF3B78E7, 0xFF009688, 0xFF6557D2, 0xFFF5821F, 0xFF2E7D32).map { desktop(it.toInt()).toBitmap().asImageBitmap() }
    private val android = Feature.ANDROID
    private fun device(seat: Int, change: ClassroomDevice.() -> ClassroomDevice = { this }) = ClassroomDevice(
        "r204-%02d".format(seat), "r204", "%02d".format(seat), Connection.CONNECTED, "android", android, picture = PictureState.OK,
        kioskApps = listOf(KioskApp("org.geogebra", "GeoGebra"), KioskApp("com.android.chrome", "Chrome")),
        kioskOffers = KioskOffers(true, listOf("Klassenarbeit", "Lesezeit"), listOf(KioskPage("https://anton.app/", "ANTON"), KioskPage("https://lernsax.example", "LernSax")), true),
    ).change()

    private val devices = listOf(
        device(1), device(2) { copy(sign = Sign.QUESTION, signOrder = 1) },
        device(3) { copy(platform = "goldfish", features = Feature.LEGACY, user = "Mia Muster") },
        device(4) { copy(locked = true, blocks = setOf(Block.INTERNET, Block.LOCALSEND)) }, device(5) { copy(mark = Mark.RESTARTED) },
        device(6) { copy(picture = PictureState.OFF) }, device(7) { copy(connection = Connection.CONNECTING, picture = PictureState.STARTING) },
        device(8) { copy(features = android - Feature.CONTROL, picture = PictureState.NONE, kiosk = Restriction(listOf("org.geogebra"), set = "Klassenarbeit"), gaps = setOf(Gap.FILES)) }, device(9) { copy(sign = Sign.DONE, signOrder = 2) },
        device(10) { copy(connection = Connection.GONE, canWake = true, platform = "goldfish", features = Feature.LEGACY) },
    )
    private val room = ClassroomState(
        "r204", listOf("r204", "r205"), devices,
        RoomSwitch.ALL.associateWith { SwitchState(it == RoomSwitch.Blocked(Block.INTERNET), if (it == RoomSwitch.Lock) SwitchState.Count(1, 8) else null) },
        WebfilterSettings(WebfilterSettings.Mode.BLOCK, setOf(WebfilterSettings.Category.AI), listOf("example.org"), emptyList()),
    )

    private val pictureOf: @Composable (ClassroomDevice) -> ImageBitmap? = {
        if (it.picture == PictureState.OK) pictures[it.seat.toInt() % pictures.size] else null
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        compose.setContent { GuppyTheme(content = content) }
        save(name)
    }

    private fun save(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/screenshots/$name.png")
    }

    @Test fun overview() = shot("teacher-overview") { ClassroomScreen(room, false, object : ClassroomActions {}, pictureOf = pictureOf) }

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-land-night-mdpi")
    fun overviewDark() = shot("teacher-overview-dark") { ClassroomScreen(room, true, object : ClassroomActions {}, pictureOf = pictureOf) }

    @Test
    @Config(qualifiers = "de-w800dp-h1280dp-port-mdpi")
    fun portrait() = shot("teacher-overview-portrait") { ClassroomScreen(room, true, object : ClassroomActions {}, pictureOf = pictureOf) }

    @Test fun empty() = shot("teacher-empty") { ClassroomScreen(room.copy(devices = emptyList()), false, object : ClassroomActions {}) }

    @Test fun webfilter() = shot("teacher-webfilter") { WebfilterDialog(room.webfilter, {}) {} }

    @Test
    fun menuAndDialogs() {
        val calls = mutableListOf<String>()
        val actions = object : ClassroomActions {
            override fun setRoom(switch: RoomSwitch, on: Boolean) { calls += "room $switch $on" }
            override fun setDevice(name: String, switch: RoomSwitch, on: Boolean) { calls += "$name $switch $on" }
            override fun open(name: String, mode: ViewMode) { calls += "$name $mode" }
            override fun reset(names: Collection<String>?) { calls += "reset $names" }
            override fun askKioskIcons(names: Collection<String>?) { calls += "icons $names" }
            override fun kiosk(names: Collection<String>?, wanted: Restriction, minutes: Int) {
                calls += "kiosk $names ${wanted.set}${wanted.home} ${wanted.packages} ${wanted.addresses} $minutes"
            }
        }
        compose.setContent { GuppyTheme { ClassroomScreen(room.copy(devices = devices.take(1)), false, actions, pictureOf = pictureOf) } }
        compose.onNodeWithText("r204-01").performClick()
        compose.onNodeWithText("Bildschirme").performClick()
        compose.onNodeWithContentDescription("Mehr").performClick()
        save("teacher-menu")
        compose.onNodeWithText("Steuern").performClick()
        compose.onNodeWithContentDescription("Mehr").performClick()
        compose.onNodeWithText("Zurücksetzen").performScrollTo().performClick()
        compose.onNodeWithText("r204-01 zurücksetzen?").assertExists()
        assertTrue("asks first", calls.none { it.startsWith("reset") })
        compose.onNodeWithText("Zurücksetzen").performClick()
        compose.onNodeWithText("Nur bestimmte Apps auf allen Tablets …").performScrollTo().performClick()
        compose.onNodeWithText("Klassenarbeit").performClick()
        compose.onNodeWithText("Starten").performClick()
        // A website alone, without the browser.
        compose.onNodeWithText("Nur bestimmte Apps auf allen Tablets …").performScrollTo().performClick()
        compose.onNodeWithText("Eigene Auswahl").performClick()
        compose.onNodeWithText("Starten").assertIsNotEnabled()
        compose.onNodeWithText("ANTON").performScrollTo().performClick()
        compose.onNodeWithText("30 Min.").performScrollTo().performClick()
        compose.onNodeWithText("Starten").performClick()
        assertEquals(
            listOf(
                "r204-01 WATCH", "room Lock true", "r204-01 CONTROL", "reset [r204-01]",
                "icons null", "kiosk null Klassenarbeitfalse [] [] 60", "icons null", "kiosk null false [] [https://anton.app/] 30",
            ),
            calls,
        )
    }

    @Test
    fun kioskDialog() {
        val icon = IntArray(KIOSK_ICON_SIZE * KIOSK_ICON_SIZE) { 0xFF009688.toInt() }
        compose.setContent { GuppyTheme { KioskDialog(devices, mapOf("org.geogebra" to icon, "https://anton.app/" to icon), {}) { _, _ -> } } }
        compose.onNodeWithText("Eigene Auswahl").performClick()
        save("teacher-kiosk")
    }

    @Test
    fun withoutTheFilesTheDialogSaysSo() {
        val hint = "Ohne „Meine Dateien“ können die Apps keine Dateien öffnen oder speichern."
        val files = devices.take(1).map { it.copy(kioskApps = it.kioskApps + KioskApp("io.github.wi_wissen.goldfish", "Meine Dateien"), kioskOffers = KioskOffers()) }
        compose.setContent { GuppyTheme { KioskDialog(files, emptyMap(), {}) { _, _ -> } } }
        compose.onNodeWithText(hint).assertExists()
        compose.onNodeWithText("Meine Dateien").performClick()
        compose.onNodeWithText(hint).assertDoesNotExist()
    }

    @Test
    fun webfilterTakesOnlyAddresses() {
        var settings = WebfilterSettings.DEFAULT
        compose.setContent { GuppyTheme { WebfilterDialog(settings, { settings = it }) {} } }
        val field = compose.onNodeWithText("Seite hinzufügen, etwa example.org")
        field.performTextInput("https://www.Example.org/a/")
        compose.onNodeWithContentDescription("Hinzufügen").performClick()
        assertEquals(listOf("example.org/a"), settings.block)
    }

    private val view = LargeViewState("r204-02", "02", ViewMode.CONTROL, desktop(0xFF3B78E7.toInt(), 1280, 800))

    @Test fun privateView() = shot("teacher-view-private") { LargeView(view.copy(secluded = true, frame = desktop(0xFF1B2B4B.toInt(), 1280, 800)), object : LargeViewActions {}) }

    @Test fun largeView() = shot("teacher-view-control") { LargeView(view, object : LargeViewActions {}) }

    @Test
    fun touchesGoToTheDevice() {
        val points = mutableListOf<Pair<Pair<Int, Int>, Set<RemoteView.Button>>>()
        val actions = object : LargeViewActions {
            override fun pointer(x: Int, y: Int, buttons: Set<RemoteView.Button>) { points += (x to y) to buttons }
        }
        compose.setContent { GuppyTheme { LargeView(view, actions) } }
        compose.onRoot().performTouchInput { click(center) }
        assertEquals(setOf(RemoteView.Button.LEFT), points.first().second)
        assertEquals("let go again", emptySet<RemoteView.Button>(), points.last().second)
        assertEquals(640, points.first().first.first)
    }

    @Test
    fun watchingSendsNothing() {
        var touched = false
        val actions = object : LargeViewActions {
            override fun pointer(x: Int, y: Int, buttons: Set<RemoteView.Button>) { touched = true }
        }
        compose.setContent { GuppyTheme { LargeView(view.copy(mode = ViewMode.WATCH), actions) } }
        compose.onRoot().performTouchInput { click(center) }
        assertTrue(!touched)
    }

    @Test
    fun pointsInThePicture() {
        assertEquals(0 to 0, toPicture(0f, 100f, IntSize(1000, 825), 1600, 1000))
        assertEquals(800 to 500, toPicture(500f, 412.5f, IntSize(1000, 825), 1600, 1000))
        assertNull("the black border", toPicture(500f, 10f, IntSize(1000, 825), 1600, 1000))
        assertNull(toPicture(5f, 5f, IntSize(0, 0), 1600, 1000))
    }

    @Test
    fun keysOfARealKeyboard() {
        fun key(code: Int, meta: Int = 0) = Keys.of(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, meta))
        assertEquals(0xff0d, key(KeyEvent.KEYCODE_ENTER))
        assertEquals(0xffbe, key(KeyEvent.KEYCODE_F1))
        assertEquals('a'.code, key(KeyEvent.KEYCODE_A))
        assertEquals('A'.code, key(KeyEvent.KEYCODE_A, KeyEvent.META_SHIFT_ON))
        assertEquals("Ctrl+C", 'c'.code, key(KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON))
        assertNull(key(KeyEvent.KEYCODE_VOLUME_UP))
    }

    @Test
    fun knownDevicesSurvive() {
        val known = listOf(KnownDevice("r204-01", "r204", "01", listOf("aa:bb:cc:dd:ee:ff")))
        assertEquals(known, TeacherController.known(TeacherController.text(known)))
        assertEquals(emptyList<KnownDevice>(), TeacherController.known("rubbish"))
        assertEquals(emptyList<KnownDevice>(), TeacherController.known(null))
    }
}
