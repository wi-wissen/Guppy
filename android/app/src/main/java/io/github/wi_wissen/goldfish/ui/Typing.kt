package io.github.wi_wissen.goldfish.ui

import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType

/**
 * For a name that counts letter by letter: of an account, a Wi-Fi, a room. Without autocorrection alone Google's keyboard
 * still makes "Mia" of "mia" when Enter is pressed, seen on Android 16, and the sign-in fails. The address of a mail is
 * no word to a keyboard, and it has the @ that some names need.
 */
internal val ExactName = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Next)

/** Asks the keyboard to learn nothing from the fields in [content]: the next pupil would be offered what was typed. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Unlearned(content: @Composable () -> Unit) = InterceptPlatformTextInput(NothingLearned, content)

@OptIn(ExperimentalComposeUiApi::class)
private val NothingLearned = PlatformTextInputInterceptor { request, next ->
    next.startInputMethod(
        PlatformTextInputMethodRequest { info -> request.createInputConnection(info).also { info.learnNothing() } },
    )
}

/** Trial only: the field as it was before. */
@Volatile internal var asBefore = false
internal val Before = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next)

internal fun EditorInfo.learnNothing() {
    if (asBefore) return
    imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
}
