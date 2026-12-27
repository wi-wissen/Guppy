package io.github.wi_wissen.goldfish.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.webapp.IconPicture

/** Stands in place of a page. */
enum class PageProblem(val title: Int, val text: Int) {
    OFFLINE(R.string.web_offline, R.string.web_offline_text),
    CERTIFICATE(R.string.web_certificate, R.string.web_certificate_text),
    FILTERED(R.string.web_filtered, R.string.web_filtered_text),
    FOREIGN(R.string.web_foreign, R.string.web_foreign_text),
    NO_WEB_VIEW(R.string.web_none, R.string.web_none_text),
}

data class WebAppState(
    val name: String = "",
    val icon: ImageBitmap? = null,
    /** The website's own colour, for the status bar and while it loads. */
    val color: Int? = null,
    /** Nothing of the website is there yet. */
    val splash: Boolean = false,
    /** How far the page is pulled down, 1: far enough to load it again. */
    val pull: Float = 0f,
    val reloading: Boolean = false,
    val problem: PageProblem? = null,
    /** The server that asks for a name and a password. */
    val asking: String? = null,
)

class WebAppActions(
    val again: () -> Unit = {},
    val signIn: (String, String) -> Unit = { _, _ -> },
    val cancelSignIn: () -> Unit = {},
)

/** A website as an app: nothing but the page, below a status bar in its colour. */
@Composable
fun WebAppScreen(state: WebAppState, actions: WebAppActions, messages: SnackbarHostState = remember { SnackbarHostState() }, page: @Composable (Modifier) -> Unit) {
    val ground = state.color?.let(::Color) ?: MaterialTheme.colorScheme.surfaceContainer
    val onGround = if (IconPicture.isLight(ground.toArgb())) Brand.DeepNavy else Color.White
    Column(Modifier.fillMaxSize().background(ground)) {
        Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars))
        Box(Modifier.fillMaxWidth().weight(1f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            page(Modifier.fillMaxSize())
            if (state.splash) Splash(state, ground, onGround)
            if (state.problem != null) Problem(state.problem, actions)
            if (state.pull > 0f || state.reloading) PullMark(state)
            SnackbarHost(messages, Modifier.align(Alignment.BottomCenter))
        }
    }
    if (state.asking != null) SignInDialog(state.asking, actions)
}

/** As an app shows its icon while it starts. */
@Composable
private fun Splash(state: WebAppState, ground: Color, onGround: Color) {
    Column(
        Modifier.fillMaxSize().background(ground),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        state.icon?.let { Image(it, null, Modifier.size(112.dp)) }
        Text(state.name, Modifier.padding(horizontal = 32.dp), color = onGround, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    }
}

@Composable
private fun BoxScope.PullMark(state: WebAppState) {
    Surface(
        Modifier.align(Alignment.TopCenter).padding(top = (8 + 40 * state.pull).dp).size(44.dp).alpha(if (state.reloading) 1f else state.pull),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = 4.dp,
    ) {
        val inside = Modifier.padding(10.dp)
        if (state.reloading) CircularProgressIndicator(inside, strokeWidth = 3.dp) else CircularProgressIndicator({ state.pull }, inside, strokeWidth = 3.dp)
    }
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
            Button(actions.again, Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.web_again)) }
        }
    }
}

@Composable
private fun SignInDialog(host: String, actions: WebAppActions) {
    asBefore = android.provider.Settings.Global.getInt(androidx.compose.ui.platform.LocalContext.current.contentResolver, "guppy_before", 0) == 1
    var user by remember(host) { mutableStateOf("") }
    var password by remember(host) { mutableStateOf("") }
    val first = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = actions.cancelSignIn,
        title = { Text(stringResource(R.string.web_sign_in)) },
        text = {
            LaunchedEffect(host) { first.requestFocus() } // in here: the dialog is a window of its own
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.web_sign_in_text, host))
                OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth().focusRequester(first), label = { Text(stringResource(R.string.files_user)) }, singleLine = true, keyboardOptions = if (asBefore) Before else ExactName)
                OutlinedTextField(
                    password,
                    { password = it },
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.wifi_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { actions.signIn(user, password) }),
                )
            }
        },
        confirmButton = { Button({ actions.signIn(user, password) }) { Text(stringResource(R.string.files_sign_in)) } },
        dismissButton = { TextButton(actions.cancelSignIn) { Text(stringResource(R.string.cancel)) } },
    )
}
