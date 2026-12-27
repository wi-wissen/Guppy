package io.github.wi_wissen.goldfish.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R

/** Inside Android's setup assistant: the setup code beside the QR code, and the number of this tablet. */
@Composable
fun QrSetupScreen(busy: Boolean, problem: String?, onLater: () -> Unit, onSetUp: (String, String) -> Unit) {
    var code by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    val ready = code.isNotBlank() && number.isNotBlank() && !busy
    val go = { if (ready) onSetUp(code, number.trim()) }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(painterResource(R.drawable.mark), null, Modifier.size(88.dp))
            Text(stringResource(R.string.qr_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                stringResource(R.string.qr_text),
                Modifier.padding(top = 8.dp, bottom = 24.dp).widthIn(max = 420.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    code,
                    { code = it },
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.qr_code)) },
                    placeholder = { Text("7K3QX-9MB2D") },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                )
                OutlinedTextField(
                    number,
                    { number = it },
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.device_number)) },
                    singleLine = true,
                    enabled = !busy,
                    isError = problem != null,
                    supportingText = problem?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { go() }),
                )
                Button(go, Modifier.fillMaxWidth(), enabled = ready) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.qr_set_up))
                }
                TextButton(onLater, Modifier.fillMaxWidth(), enabled = !busy) { Text(stringResource(R.string.qr_later)) }
            }
        }
    }
}
