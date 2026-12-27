package io.github.wi_wissen.goldfish

import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.UserName
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UserNameTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun View.all(): List<View> = listOf(this) + ((this as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { group.getChildAt(it).all() } } ?: emptyList())

    @Test
    fun `the keyboard is told that a username is no word`() {
        compose.setContent { GuppyTheme { BasicTextField("", {}, Modifier.testTag("name"), keyboardOptions = UserName) } }
        compose.onNodeWithTag("name").performClick()
        compose.waitForIdle()
        val said = compose.activity.window.decorView.all().firstNotNullOf { view -> EditorInfo().takeIf { view.onCreateInputConnection(it) != null } }
        assertEquals(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, said.inputType and InputType.TYPE_MASK_VARIATION)
        assertEquals("nothing is corrected or begins with a capital", 0, said.inputType and (InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_CAP_WORDS))
        assertEquals(EditorInfo.IME_ACTION_NEXT, said.imeOptions and EditorInfo.IME_MASK_ACTION)
    }
}
