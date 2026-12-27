package io.github.wi_wissen.goldfish

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.WebAppActions
import io.github.wi_wissen.goldfish.ui.WebAppScreen
import io.github.wi_wissen.goldfish.ui.WebAppState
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
class WebAppScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `the keyboard alone leads through the password dialog`() {
        val given = mutableListOf<Pair<String, String>>()
        var state by mutableStateOf(WebAppState("Schule"))
        compose.setContent { GuppyTheme { WebAppScreen(state, WebAppActions(signIn = { user, password -> given += user to password })) { Box(it) } } }
        state = state.copy(asking = "plan.schule.example")
        compose.waitForIdle()
        compose.onNodeWithText("Benutzername").assertIsFocused()
        compose.onNodeWithText("Benutzername").performTextInput("mia")
        compose.onNodeWithText("Benutzername").performKeyInput { pressKey(Key.Enter) }
        compose.onNodeWithText("Passwort").assertIsFocused()
        compose.onNodeWithText("Passwort").performTextInput("geheim")
        compose.onNodeWithText("Passwort").performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf("mia" to "geheim"), given)
    }
}
