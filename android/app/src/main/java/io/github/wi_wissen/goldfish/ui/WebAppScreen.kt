package io.github.wi_wissen.goldfish.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R

/** Stands in place of a page. */
enum class PageProblem(val title: Int, val text: Int) {
    OFFLINE(R.string.web_offline, R.string.web_offline_text),
    CERTIFICATE(R.string.web_certificate, R.string.web_certificate_text),
    FILTERED(R.string.web_filtered, R.string.web_filtered_text),
    FOREIGN(R.string.web_foreign, R.string.web_foreign_text),
}

data class WebAppState(
    val name: String = "",
    val icon: ImageBitmap? = null,
    /** Null: loaded. */
    val progress: Float? = null,
    val problem: PageProblem? = null,
    /** The server that asks for a name and a password. */
    val asking: String? = null,
)

class WebAppActions(
    val back: () -> Unit = {},
    val reload: () -> Unit = {},
    val home: () -> Unit = {},
    val signIn: (String, String) -> Unit = { _, _ -> },
    val cancelSignIn: () -> Unit = {},
)

/** A website as an app: a narrow bar without an address, below it the page. */
@Composable
fun WebAppScreen(state: WebAppState, actions: WebAppActions, messages: SnackbarHostState = remember { SnackbarHostState() }, page: @Composable (Modifier) -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(actions.back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.web_back)) }
                state.icon?.let { Image(it, null, Modifier.padding(start = 4.dp).size(28.dp)) }
                Text(
                    state.name,
                    Modifier.weight(1f).padding(horizontal = 12.dp),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(actions.reload) { Icon(Icons.Filled.Refresh, stringResource(R.string.web_reload)) }
                IconButton(actions.home) { Icon(Icons.Filled.Home, stringResource(R.string.web_home)) }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                page(Modifier.fillMaxSize())
                if (state.problem != null) Problem(state.problem, actions)
                if (state.progress != null) LinearProgressIndicator({ state.progress }, Modifier.fillMaxWidth().align(Alignment.TopCenter))
                SnackbarHost(messages, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
    if (state.asking != null) SignInDialog(state.asking, actions)
}

@Composable
private fun Problem(problem: PageProblem, actions: WebAppActions) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Text(stringResource(problem.title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(stringResource(problem.text), Modifier.widthIn(max = 480.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(actions.home) { Text(stringResource(R.string.web_home)) }
                Button(actions.reload) { Text(stringResource(R.string.web_again)) }
            }
        }
    }
}

@Composable
private fun SignInDialog(host: String, actions: WebAppActions) {
    var user by remember(host) { mutableStateOf("") }
    var password by remember(host) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = actions.cancelSignIn,
        title = { Text(stringResource(R.string.web_sign_in)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.web_sign_in_text, host))
                OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.files_user)) }, singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                OutlinedTextField(
                    password,
                    { password = it },
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.wifi_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
                )
            }
        },
        confirmButton = { Button({ actions.signIn(user, password) }) { Text(stringResource(R.string.files_sign_in)) } },
        dismissButton = { TextButton(actions.cancelSignIn) { Text(stringResource(R.string.cancel)) } },
    )
}
