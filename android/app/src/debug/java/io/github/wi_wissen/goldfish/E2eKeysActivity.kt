package io.github.wi_wissen.goldfish

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Trial, not for main: who puts the first letter in twice? */
class E2eKeysActivity : ComponentActivity() {
    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        text = ""
        val kind = intent.getStringExtra("kind")
        log("new $kind")
        if (kind == "edit") {
            val view = object : EditText(this) {
                override fun onCreateInputConnection(info: EditorInfo): InputConnection? = super.onCreateInputConnection(info)?.let(::Told)
            }
            view.setSingleLine()
            setContentView(view)
            view.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = changed(s.toString())
                override fun afterTextChanged(s: android.text.Editable?) = Unit
            })
            view.requestFocus()
            view.post { getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(view, 0) }
            return
        }
        setContent {
            val focus = remember { FocusRequester() }
            InterceptPlatformTextInput({ request, next ->
                next.startInputMethod(object : PlatformTextInputMethodRequest {
                    override fun createInputConnection(outAttributes: EditorInfo): InputConnection = Told(request.createInputConnection(outAttributes))
                })
            }) {
                val modifier = Modifier.padding(80.dp).focusRequester(focus)
                if (kind == "state") {
                    val state = rememberTextFieldState()
                    LaunchedEffect(Unit) { snapshotFlow { state.text.toString() }.collect(::changed) }
                    OutlinedTextField(state, modifier)
                } else {
                    var value by remember { mutableStateOf("") }
                    val options = if (kind == "code") KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false, KeyboardType.Ascii) else KeyboardOptions.Default
                    OutlinedTextField(value, { value = it; changed(it) }, modifier, singleLine = true, keyboardOptions = options)
                }
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val done = super.dispatchKeyEvent(event)
        log("key ${KeyEvent.keyCodeToString(event.keyCode)} action=${event.action} device=${event.deviceId} source=${event.source.toString(16)} repeat=${event.repeatCount} flags=${event.flags.toString(16)} late=${SystemClock.uptimeMillis() - event.eventTime} used=$done")
        return done
    }

    private fun changed(now: String) {
        if (now != text) log("text '$now'")
        text = now
    }

    private class Told(target: InputConnection) : InputConnectionWrapper(target, true) {
        init { log("connection") }
        override fun commitText(text: CharSequence?, cursor: Int): Boolean { log("commitText '$text'"); return super.commitText(text, cursor) }
        override fun setComposingText(text: CharSequence?, cursor: Int): Boolean { log("setComposingText '$text'"); return super.setComposingText(text, cursor) }
        override fun setComposingRegion(start: Int, end: Int): Boolean { log("setComposingRegion $start $end"); return super.setComposingRegion(start, end) }
        override fun finishComposingText(): Boolean { log("finishComposingText"); return super.finishComposingText() }
        override fun deleteSurroundingText(before: Int, after: Int): Boolean { log("delete $before $after"); return super.deleteSurroundingText(before, after) }
        override fun sendKeyEvent(event: KeyEvent): Boolean { log("sendKeyEvent ${KeyEvent.keyCodeToString(event.keyCode)} ${event.action}"); return super.sendKeyEvent(event) }
        override fun setSelection(start: Int, end: Int): Boolean { log("setSelection $start $end"); return super.setSelection(start, end) }
    }

    companion object {
        @Volatile var text = ""
        fun log(message: String) = Log.w("GuppyKeys", message).let { }
    }
}
