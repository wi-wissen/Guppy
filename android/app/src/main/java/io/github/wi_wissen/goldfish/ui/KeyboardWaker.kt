package io.github.wi_wissen.goldfish.ui

import android.text.InputType
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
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
 * by then it is closed again, and a late one stays closed: it would lie over the page that follows.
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
        fun close() {
            // The window remembers the wish as well. On Android 11 it asked for the keyboard again, seconds after the cover had gone.
            field.windowInsetsController?.hide(WindowInsets.Type.ime())
            keyboard?.hideSoftInputFromWindow(field.windowToken, 0) // also takes back a request Android has not answered yet
        }
        var asked = 0
        do {
            close()
            delay(ASK_MS)
        } while (isThere() && ++asked < GO_TIMES)
        close() // a request that was still under way may have renewed the wish
        android.util.Log.i("Guppy", "waker done $came there ${isThere()}")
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

private const val ASK_MS = 500L
private const val COME_MS = 15_000L
private const val GO_TIMES = 10
