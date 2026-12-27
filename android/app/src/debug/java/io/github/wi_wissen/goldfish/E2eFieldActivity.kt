package io.github.wi_wissen.goldfish

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation

/** A button, a password field and a place for gestures, for the test of the remote control. Not part of any release. */
class E2eFieldActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sent = ""
        clicks = 0
        if (intent.hasExtra("ask")) requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
        holds = 0
        swiped = 0
        setContent {
            var text by remember { mutableStateOf("") }
            Column(Modifier.fillMaxSize(), Arrangement.SpaceEvenly, Alignment.CenterHorizontally) {
                OutlinedTextField(
                    text,
                    { text = it },
                    visualTransformation = if (intent.hasExtra("plain")) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    keyboardOptions = if (intent.hasExtra("plain")) KeyboardOptions(imeAction = ImeAction.Done) else KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { sent = text; text = "" }),
                )
                Button({ clicks++ }, Modifier.fillMaxSize(0.5f)) { Text("click") }
            }
            // On the right edge, beside the others.
            Box(Modifier.fillMaxSize(), Alignment.CenterEnd) {
                Text(
                    "hold and swipe",
                    Modifier.fillMaxHeight(0.6f).fillMaxWidth(0.2f).background(Color.LightGray)
                        .pointerInput(Unit) { detectTapGestures(onLongPress = { holds++ }) }
                        .pointerInput(Unit) { detectVerticalDragGestures { _, by -> swiped += by.toInt() } },
                )
            }
        }
    }

    companion object {
        @Volatile var sent = ""
        @Volatile var clicks = 0
        @Volatile var holds = 0

        /** In pixels, downwards. */
        @Volatile var swiped = 0
    }
}
