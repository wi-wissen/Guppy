package io.github.wi_wissen.goldfish.ui

import android.text.InputType
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * An emptied keyboard needs some seconds for its first start (7 to 8 on an emulator with Android 11). This lets it open
 * once behind the [cover], for a field nobody sees, so that the next person does not wait. [onDone] says whether it came;
 * by then it is closed again. [NoUninvitedKeyboard] closes one that comes back after that.
 */
@Composable
fun KeyboardWaker(onDone: (came: Boolean) -> Unit, cover: @Composable () -> Unit) {
    val context = LocalContext.current
    val keyboard = remember { context.getSystemService(InputMethodManager::class.java) }
    val field = remember {
        EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            alpha = 0f
        }
    }
    AndroidView({ field }, Modifier.size(1.dp).clearAndSetSemantics { })
    LaunchedEffect(field) {
        fun isThere() = ViewCompat.getRootWindowInsets(field)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        val came = withTimeoutOrNull(COME_MS) {
            while (!isThere()) {
                field.requestFocus()
                keyboard?.showSoftInput(field, 0)
                delay(ASK_MS)
            }
            delay(ASK_MS) // it is drawn as well
            true
        } == true
        var asked = 0
        do {
            keyboard?.hideSoftInputFromWindow(field.windowToken, 0) // also takes back a request Android has not answered yet
            delay(ASK_MS)
        } while (isThere() && ++asked < GO_TIMES)
        onDone(came)
    }
    // A window that wants no keyboard lies above it.
    Dialog({}, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.apply {
                addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setWindowAnimations(0)
            }
        }
        cover()
    }
}

/**
 * Closes a keyboard that stands on this window although nobody is in a text field. Android 11 opens it seconds after the
 * [KeyboardWaker] has closed it: a late answer to one of its requests renews the wish that the window remembers, and the
 * window asks again as soon as it may. The keyboard then lay over the buttons of the page until somebody closed it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NoUninvitedKeyboard() {
    val view = LocalView.current
    val isThere = WindowInsets.isImeVisible
    LaunchedEffect(view, isThere) {
        if (!isThere) return@LaunchedEffect
        val keyboard = view.context.getSystemService(InputMethodManager::class.java)
        while (true) {
            delay(ASK_MS) // whoever has just touched a field is in it by then
            // A dialog has a window and a keyboard of its own.
            if (!view.hasWindowFocus() || view.rootView.findFocus()?.onCheckIsTextEditor() == true) continue
            android.util.Log.i("Guppy", "waker uninvited")
            view.windowInsetsController?.hide(android.view.WindowInsets.Type.ime())
            keyboard?.hideSoftInputFromWindow(view.windowToken, 0)
        }
    }
}

private const val ASK_MS = 500L
private const val COME_MS = 15_000L
private const val GO_TIMES = 10
