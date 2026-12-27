package io.github.wi_wissen.goldfish

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation

/** A button and a password field for the test of the remote control. Not part of any release. */
class E2eFieldActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sent = ""
        if (intent.hasExtra("ask")) requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS), 1)
        clicks = 0
        if (intent.hasExtra("ask")) requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
        setContent {
            var text by remember { mutableStateOf("") }
            Column(Modifier.fillMaxSize(), Arrangement.SpaceEvenly, Alignment.CenterHorizontally) {
                OutlinedTextField(
                    text,
                    { text = it },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { sent = text; text = "" }),
                )
                Button({ clicks++ }, Modifier.fillMaxSize(0.5f)) { Text("click") }
            }
        }
    }

    companion object {
        @Volatile var sent = ""
        @Volatile var clicks = 0
    }
}
