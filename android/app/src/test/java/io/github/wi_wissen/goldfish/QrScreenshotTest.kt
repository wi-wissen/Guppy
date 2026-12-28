package io.github.wi_wissen.goldfish

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.wi_wissen.goldfish.setup.qr.QrActions
import io.github.wi_wissen.goldfish.setup.qr.QrProblem
import io.github.wi_wissen.goldfish.setup.qr.QrSetupScreen
import io.github.wi_wissen.goldfish.setup.qr.QrState
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w1280dp-h800dp-land-mdpi")
class QrScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private fun shot(name: String, state: QrState) = compose.bothLooks(name.removeSuffix("-dark")) { QrSetupScreen(state, QrActions()) }

    private fun save(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/screenshots/$name.png")
    }

    @Test
    fun codeIsSentAsTyped() {
        val sent = mutableListOf<String>()
        compose.setContent { GuppyTheme { QrSetupScreen(QrState.Code(), QrActions(enter = { sent += it })) } }
        compose.onNodeWithText("Weiter").assertIsNotEnabled()
        compose.onNodeWithText("Einrichtungscode").performTextInput("ABCDE-12345")
        compose.onNodeWithText("Weiter").assertIsEnabled()
        save("qr-code")
        compose.onNodeWithText("Weiter").performClick()
        assertEquals(listOf("ABCDE-12345"), sent)
    }

    @Test
    fun roomOfTheCodeCanBeChanged() {
        val sent = mutableListOf<Pair<String, String>>()
        compose.setContent { GuppyTheme { QrSetupScreen(QrState.Place("r204"), QrActions(place = { room, number -> sent += room to number })) } }
        compose.onNodeWithText("Weiter").assertIsNotEnabled()
        compose.onNodeWithText("r204").performTextReplacement("r205")
        compose.onNodeWithText("Nummer").performTextInput("07")
        save("qr-place")
        compose.onNodeWithText("Weiter").performClick()
        assertEquals(listOf("r205" to "07"), sent)
    }

    /** The keyboard takes the lower part of the page: the field in use stays visible, and "Next" leads to the number. */
    private fun keyboardCovers(left: Int, fontScale: Float, name: String) {
        var height by mutableStateOf<Int?>(null)
        compose.setContent {
            GuppyTheme {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                    Box(height?.let { Modifier.height(it.dp) } ?: Modifier.fillMaxHeight()) { QrSetupScreen(QrState.Place(), QrActions()) }
                }
            }
        }
        compose.onNodeWithText("Raum").performClick()
        height = left
        compose.onNodeWithText("Raum").assertIsFocused().assertIsDisplayed().performTextInput("r204")
        compose.onNodeWithText("r204").performImeAction()
        compose.onNodeWithText("Nummer").assertIsFocused().assertIsDisplayed()
        save(name)
    }

    @Test fun keyboardInLandscape() = keyboardCovers(400, 1f, "qr-place-keyboard")

    @Test fun keyboardWithLargeText() = keyboardCovers(360, 2f, "qr-place-keyboard-large-text")

    @Test
    @Config(qualifiers = "de-w600dp-h960dp-port-mdpi")
    fun keyboardInPortraitWithLargeText() = keyboardCovers(420, 2f, "qr-place-keyboard-portrait")

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-land-night-mdpi")
    fun wrongCode() = shot("qr-code-wrong-dark", QrState.Code(wrong = true))

    @Test
    @Config(qualifiers = "de-w600dp-h960dp-port-mdpi")
    fun badFiles() = shot(
        "qr-problems-portrait",
        QrState.Failed(listOf(QrProblem("", "network.json: ein WPA-WLAN-Passwort hat 8 bis 63 Zeichen."))),
    )

    @Test fun wrongPlace() = shot("qr-place-wrong", QrState.Place("r 204", "07", wrong = true))

    @Test fun nameAsksNothing() = shot("qr-name-busy", QrState.Name("r204-03", busy = true))

    @Test fun name() = shot("qr-name", QrState.Name("r204-03"))

    @Test fun files() = shot("qr-files", QrState.Files("r204-07"))

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-land-night-mdpi")
    fun filesDark() = shot("qr-files-dark", QrState.Files("r204-07"))
}
