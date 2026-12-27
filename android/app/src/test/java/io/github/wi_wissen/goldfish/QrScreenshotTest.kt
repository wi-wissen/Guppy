package io.github.wi_wissen.goldfish

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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

    private fun shot(name: String, state: QrState) {
        compose.setContent { GuppyTheme { QrSetupScreen(state, QrActions()) } }
        save(name)
    }

    private fun save(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/screenshots/$name.png")
    }

    @Test
    fun codeIsSentAsTyped() {
        val sent = mutableListOf<Pair<String, String>>()
        compose.setContent { GuppyTheme { QrSetupScreen(QrState.Code(), QrActions(enter = { code, number -> sent += code to number })) } }
        compose.onNodeWithText("Weiter").assertIsNotEnabled()
        compose.onNodeWithText("Einrichtungscode").performTextInput("ABCDE-12345")
        compose.onNodeWithText("Nummer").performTextInput("07")
        compose.onNodeWithText("Weiter").assertIsEnabled()
        save("qr-code")
        compose.onNodeWithText("Weiter").performClick()
        assertEquals(listOf("ABCDE-12345" to "07"), sent)
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-land-night-mdpi")
    fun wrongCode() = shot("qr-code-wrong-dark", QrState.Code(message = QrState.Message.WRONG_CODE))

    @Test
    @Config(qualifiers = "de-w600dp-h960dp-port-mdpi")
    fun badFiles() = shot(
        "qr-problems-portrait",
        QrState.Code(message = QrState.Message.BAD_FILES, problems = listOf(QrProblem("", "network.json: ein WPA-WLAN-Passwort hat 8 bis 63 Zeichen."))),
    )

    @Test fun help() = shot("qr-help", QrState.Help("r204-07"))

    @Test
    @Config(qualifiers = "de-w600dp-h960dp-port-night-mdpi")
    fun helpPortraitDark() = shot("qr-help-portrait-dark", QrState.Help("r204-07"))

    @Test
    @Config(qualifiers = "en-w1280dp-h800dp-land-mdpi")
    fun helpEnglish() {
        val done = mutableListOf<String>()
        compose.setContent { GuppyTheme { QrSetupScreen(QrState.Help("r204-07"), QrActions(openHelpPage = { done += "open" }, skipHelp = { done += "skip" })) } }
        compose.onNodeWithText("Open").performClick()
        compose.onNodeWithText("Skip").performClick()
        assertEquals(listOf("open", "skip"), done)
        save("qr-help-english")
    }

    @Test fun files() = shot("qr-files", QrState.Files("r204-07"))

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-land-night-mdpi")
    fun filesDark() = shot("qr-files-dark", QrState.Files("r204-07"))
}
