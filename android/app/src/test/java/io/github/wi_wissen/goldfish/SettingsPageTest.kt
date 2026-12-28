package io.github.wi_wissen.goldfish

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.SettingsActions
import io.github.wi_wissen.goldfish.ui.SettingsScreen
import io.github.wi_wissen.goldfish.ui.SettingsSection
import io.github.wi_wissen.goldfish.ui.SettingsState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1280dp-h800dp")
class SettingsPageTest {
    @get:Rule
    val compose = createComposeRule()

    private var asked = SettingsSection.LOOK
    private val restored = StateRestorationTester(compose)

    @Test
    fun `after the app has died, the page somebody asks for opens, not the last one`() {
        restored.setContent { GuppyTheme { SettingsScreen(SettingsState(), SettingsActions(), start = asked) { Text("wallpapers") } } }
        compose.onNodeWithText("wallpapers").assertIsDisplayed()
        asked = SettingsSection.CONTROLS
        restored.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("wallpapers").assertDoesNotExist()
    }
}
