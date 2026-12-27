package io.github.wi_wissen.goldfish

import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.ExactName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TypingTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun View.all(): List<View> = listOf(this) + ((this as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { group.getChildAt(it).all() } } ?: emptyList())

    /** What the keyboard is told about the field that was touched. */
    private fun said(): EditorInfo {
        compose.waitForIdle()
        return compose.activity.window.decorView.all().firstNotNullOf { view -> EditorInfo().takeIf { view.onCreateInputConnection(it) != null } }
    }

    private fun touch(options: KeyboardOptions) {
        compose.setContent { GuppyTheme { BasicTextField("", {}, Modifier.testTag("name"), keyboardOptions = options) } }
        compose.onNodeWithTag("name").performClick()
    }

    @Test
    fun `the keyboard is told that a name is no word`() {
        touch(ExactName)
        val said = said()
        assertEquals(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, said.inputType and InputType.TYPE_MASK_VARIATION)
        val changes = InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        assertEquals("nothing is corrected or begins with a capital", 0, said.inputType and changes)
        assertEquals(EditorInfo.IME_ACTION_NEXT, said.imeOptions and EditorInfo.IME_MASK_ACTION)
    }

    @Test
    fun `the keyboard is asked to learn nothing in any field`() {
        touch(KeyboardOptions.Default)
        assertNotEquals(0, said().imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
    }
}
