package io.github.wi_wissen.goldfish

import android.content.Context
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.wi_wissen.goldfish.ui.NoUninvitedKeyboard
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** A keyboard that comes although nobody is in a text field. */
@RunWith(RobolectricTestRunner::class)
class KeyboardTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val keyboard get() = compose.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    private lateinit var view: View

    private fun show() {
        compose.setContent {
            view = LocalView.current
            var text by remember { mutableStateOf("") }
            NoUninvitedKeyboard()
            Column {
                Text("page")
                BasicTextField(text, { text = it }, Modifier.testTag("field"))
            }
        }
        compose.waitForIdle()
    }

    /** As Android does when the window asks for it. */
    private fun comes() {
        compose.runOnUiThread {
            @Suppress("DEPRECATION")
            keyboard.showSoftInput(view, 0)
            val ime = WindowInsetsCompat.Type.ime()
            ViewCompat.dispatchApplyWindowInsets(view.rootView, WindowInsetsCompat.Builder().setInsets(ime, Insets.of(0, 0, 0, 300)).setVisible(ime, true).build())
        }
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
    }

    @Test
    fun `nobody has asked for it, so it goes`() {
        show()
        comes()
        assertEquals(false, shadowOf(keyboard).isSoftInputVisible)
    }

    @Test
    fun `it stays for whoever is in a text field`() {
        show()
        compose.onNodeWithTag("field").performClick()
        compose.waitForIdle()
        comes()
        assertEquals(true, shadowOf(keyboard).isSoftInputVisible)
    }
}
