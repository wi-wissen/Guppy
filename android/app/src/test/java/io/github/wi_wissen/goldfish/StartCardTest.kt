package io.github.wi_wissen.goldfish

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.Sign
import io.github.wi_wissen.goldfish.look.Look
import io.github.wi_wissen.goldfish.look.Pictures
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.RaiseState
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.StartScreen
import io.github.wi_wissen.goldfish.ui.StartState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/** The card at the top of the start screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w360dp-h640dp-port-xhdpi")
class StartCardTest {
    @get:Rule val compose = createComposeRule()
    private val samples = Samples(ApplicationProvider.getApplicationContext())
    private val pictures = Pictures(ApplicationProvider.getApplicationContext())
    private val guest = StartState("r204-07", files = true, settings = true, raise = RaiseState(connected = true), apps = samples.standardTiles, bookmarks = samples.pages).arranged()
    private val signedIn = guest.copy(user = "mia.muster")

    private val done = mutableListOf<String>()
    private var state by mutableStateOf(guest)
    private val actions = StartActions(
        files = { done += "files" },
        classroom = { done += "classroom" },
        signOut = { done += "sign out" },
        raise = { sign -> done += "raise $sign"; state = state.copy(raise = state.raise?.copy(raised = sign)) },
    )

    private fun show(first: StartState, dark: Boolean = false) {
        state = first
        compose.setContent { GuppyTheme(dark) { StartScreen(state.copy(backdrop = pictures.backdrop(Look().picture, dark)), actions, helped = false) } }
    }

    private fun touch(text: String) = compose.onNodeWithText(text).performClick()

    private fun next(value: StartState) {
        state = value
        compose.waitForIdle()
    }

    @Test
    fun `signs in and out`() {
        show(guest)
        compose.onNodeWithText("Gast").assertIsDisplayed()
        touch("Anmelden")
        next(signedIn)
        compose.onNodeWithText("Gast").assertDoesNotExist()
        touch("Abmelden")
        next(guest.copy(files = false, classroomSignIn = true, raise = null))
        touch("Anmelden")
        assertEquals(listOf("files", "sign out", "classroom"), done)
    }

    @Test
    fun `raises a sign and takes it back`() {
        show(signedIn)
        touch("Melden")
        touch("Bitte langsamer")
        compose.onNodeWithText("Melden").assertDoesNotExist()
        compose.onNodeWithContentDescription("Bitte langsamer zurücknehmen").assertHasClickAction().performClick()
        compose.onNodeWithText("Melden").assertIsDisplayed()
        assertEquals(listOf("raise ${Sign.SLOWER}", "raise null"), done)
    }

    @Test
    fun `without a teacher it says so and raises nothing`() {
        show(signedIn.copy(raise = RaiseState(connected = false)))
        touch("Melden")
        assertEquals("Gerade ist keine Lehrkraft verbunden.", ShadowToast.getTextOfLatestToast())
        compose.onNodeWithText("Frage").assertDoesNotExist()
        assertTrue(done.isEmpty())
    }

    @Test
    fun `the choices close for good when the teacher goes`() {
        show(signedIn)
        touch("Melden")
        next(signedIn.copy(raise = RaiseState(connected = false)))
        compose.onNodeWithText("Frage").assertDoesNotExist()
        next(signedIn)
        compose.onNodeWithText("Frage").assertDoesNotExist()
    }

    @Test
    fun `a teacher has the classroom in that place`() {
        show(guest.copy(user = "e.beyer", teacher = true, classroom = true, raise = null))
        compose.onNodeWithText("Melden").assertDoesNotExist()
        touch("Klassenraum")
        assertEquals(listOf("classroom"), done)
    }

    @Test
    fun `only the name is left where there is nothing to do`() {
        show(guest.copy(files = false, raise = null))
        compose.onNodeWithText("r204-07").assertIsDisplayed()
        listOf("Gast", "Anmelden", "Melden").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
    }

    @Test
    fun `a long name leaves room for the buttons, and a long sign for the name`() {
        show(signedIn.copy(user = LONG, raise = RaiseState(true, Sign.QUESTION)))
        listOf("Abmelden", "Frage").forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed() }
        listOf("Abmelden", "Frage").forEach { assertTrue("$it is cut", !isCut(it)) }
        assertTrue(isCut(LONG))
        Sign.entries.forEach { sign ->
            next(signedIn.copy(raise = RaiseState(true, sign)))
            assertTrue("$sign leaves no room", !isCut("mia.muster"))
        }
    }

    @Test
    @Config(qualifiers = "en-w360dp-h640dp-port-xhdpi")
    fun `in English too`() {
        show(signedIn)
        listOf("mia.muster", "Sign out", "Raise a sign").forEach { assertTrue("$it is cut", !isCut(it)) }
        captureScreenRoboImage("build/outputs/screenshots/start-card-phone-english.png")
    }

    private fun isCut(text: String): Boolean {
        val lines = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(lines)
        return lines.single().isLineEllipsized(0)
    }

    @Test
    fun `pictures on a phone`() = pictures("phone")

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-land-mdpi")
    fun `pictures on a tablet`() = pictures("tablet")

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-land-mdpi")
    fun `dark pictures on a tablet`() = pictures("dark", dark = true)

    @Test
    @Config(qualifiers = "de-w800dp-h1280dp-port-mdpi")
    fun `pictures on an upright tablet`() = pictures("upright")

    private fun pictures(screen: String, dark: Boolean = false) {
        show(guest, dark)
        listOf(
            "guest" to guest,
            "signed-in" to signedIn,
            "raised" to signedIn.copy(raise = RaiseState(true, Sign.QUESTION)),
            "no-teacher" to signedIn.copy(raise = RaiseState(false)),
            "teacher" to guest.copy(user = "e.beyer", teacher = true, classroom = true, raise = null),
            "nothing" to guest.copy(files = false, raise = null),
            "long" to signedIn.copy(user = LONG, raise = RaiseState(true, Sign.SLOWER)),
            "blocked" to signedIn.copy(blocks = setOf(Block.INTERNET), date = DATE),
            "date" to signedIn.copy(date = DATE),
            "kiosk" to signedIn.copy(date = DATE, kiosk = true, byTeacher = true, kioskUntil = "10:30", home = null, settings = false, apps = guest.apps.take(1), bookmarks = emptyList()),
        ).forEach { (name, case) ->
            next(case)
            captureScreenRoboImage("build/outputs/screenshots/start-card-$screen-$name.png")
        }
    }

    @Test
    fun `pictures with the largest text`() {
        RuntimeEnvironment.setFontScale(2f)
        show(signedIn)
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/screenshots/start-card-phone-large-text.png")
    }

    @Test
    fun `the date is below the card where Android's bar is there and tells nobody`() {
        val kiosk = guest.copy(bar = false, kiosk = true, home = null)
        show(kiosk)
        compose.onNodeWithText(DATE).assertIsDisplayed()
        next(kiosk.copy(kiosk = false))
        compose.onNodeWithText(DATE).assertDoesNotExist()
    }

    private companion object {
        const val DATE = "Montag, 28. Dezember"
        const val LONG = "maximiliane-katharina.von-hohenstein"
    }
}
