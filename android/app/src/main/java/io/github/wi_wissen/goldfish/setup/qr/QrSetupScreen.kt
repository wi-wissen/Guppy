package io.github.wi_wissen.goldfish.setup.qr

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R

class QrActions(
    val enter: (code: String, number: String) -> Unit = { _, _ -> },
    val confirm: () -> Unit = {},
    val change: () -> Unit = {},
    val openFilesPage: () -> Unit = {},
    val openHelpPage: () -> Unit = {},
    val skipHelp: () -> Unit = {},
    val useUsb: () -> Unit = {},
)

/** What is typed. Not saveable on purpose: the code opens the admin password, it must not land in the saved state. */
class QrInput {
    var code by mutableStateOf("")
    var number by mutableStateOf("")
}

@Composable
fun QrSetupScreen(state: QrState, actions: QrActions, input: QrInput = remember { QrInput() }) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Column(
                Modifier.widthIn(max = 460.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Image(painterResource(if (isSystemInDarkTheme()) R.drawable.mark_dark else R.drawable.mark), null, Modifier.size(96.dp))
                when (state) {
                    is QrState.Code -> CodePage(state, input.code, { input.code = it }, input.number, { input.number = it }) { actions.enter(input.code, input.number) }
                    is QrState.Name -> NamePage(state, actions)
                    is QrState.Files -> FilesPage(state, actions.openFilesPage)
                    is QrState.Help -> HelpPage(state, actions)
                    QrState.Done -> Texts(stringResource(R.string.qr_title), stringResource(R.string.qr_ending))
                }
                if (state is QrState.Files || state is QrState.Help || state is QrState.Code && !state.busy) {
                    TextButton(actions.useUsb) { Text(stringResource(R.string.qr_use_usb)) }
                }
            }
        }
    }
}

@Composable
private fun Texts(title: String, text: String) {
    Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}

@Composable
private fun ColumnScope.CodePage(
    state: QrState.Code,
    code: String,
    onCode: (String) -> Unit,
    number: String,
    onNumber: (String) -> Unit,
    onNext: () -> Unit,
) {
    val ready = !state.busy && code.isNotBlank()
    val next = { if (ready) onNext() }
    val wrongCode = state.message == QrState.Message.WRONG_CODE
    val numberProblem = when (state.message) {
        QrState.Message.WRONG_NUMBER -> R.string.qr_wrong_number
        QrState.Message.NO_NUMBER -> R.string.qr_no_number
        QrState.Message.NOT_LISTED -> R.string.qr_not_listed
        else -> null
    }
    Texts(stringResource(R.string.qr_title), stringResource(R.string.qr_code_text))
    val codeField = @Composable { modifier: Modifier ->
        OutlinedTextField(
            code,
            onCode,
            modifier,
            enabled = !state.busy,
            label = { Text(stringResource(R.string.qr_code)) },
            placeholder = { Text("ABCDE-12345") },
            singleLine = true,
            isError = wrongCode,
            supportingText = if (wrongCode) ({ Text(stringResource(R.string.qr_wrong_code)) }) else null,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false, KeyboardType.Ascii, ImeAction.Next),
        )
    }
    val numberField = @Composable { modifier: Modifier ->
        OutlinedTextField(
            number,
            onNumber,
            modifier,
            enabled = !state.busy,
            label = { Text(stringResource(R.string.device_number)) },
            placeholder = { Text("01") },
            singleLine = true,
            isError = numberProblem != null,
            supportingText = { Text(stringResource(numberProblem ?: R.string.qr_number_hint)) },
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, KeyboardType.Ascii, ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { next() }),
        )
    }
    BoxWithConstraints {
        // One below the other, the keyboard of a tablet covers the second. Side by side needs room for large text.
        if (maxWidth / LocalDensity.current.fontScale >= 360.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                codeField(Modifier.weight(3f))
                numberField(Modifier.weight(2f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                codeField(Modifier.fillMaxWidth())
                numberField(Modifier.fillMaxWidth())
            }
        }
    }
    val message = when (state.message) {
        QrState.Message.UNREADABLE -> R.string.qr_unreadable
        QrState.Message.BAD_FILES -> R.string.qr_bad_files
        else -> null
    }
    if (message != null) {
        val german = LocalConfiguration.current.locales[0].language == "de"
        val view = remember { BringIntoViewRequester() }
        LaunchedEffect(state) { view.bringIntoView() } // it may stand below the keyboard
        Column(
            Modifier.fillMaxWidth().bringIntoViewRequester(view).semantics { liveRegion = LiveRegionMode.Assertive },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(message), color = MaterialTheme.colorScheme.error)
            state.problems.forEach { Text(if (german) it.de else it.en, style = MaterialTheme.typography.bodyMedium) }
        }
    }
    Button(next, enabled = ready) {
        if (state.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.qr_next))
    }
}

@Composable
private fun HelpPage(state: QrState.Help, actions: QrActions) {
    Texts(stringResource(R.string.qr_help_title), stringResource(R.string.qr_help_text, state.name))
    Text(stringResource(R.string.qr_help_how), textAlign = TextAlign.Center)
    SwitchPicture()
    Button(actions.openHelpPage) { Text(stringResource(R.string.qr_help_open)) }
    TextButton(actions.skipHelp) { Text(stringResource(R.string.qr_help_skip)) }
    Text(
        stringResource(R.string.qr_help_without),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
        textAlign = TextAlign.Center,
    )
}

/** What to look for on Android's page. Only a picture: nothing to touch, and nothing for a screen reader. */
@Composable
private fun SwitchPicture() {
    Surface(
        Modifier.fillMaxWidth().clearAndSetSemantics { },
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.accessibility_label), Modifier.weight(1f))
            Switch(true, null)
        }
    }
}

@Composable
private fun NamePage(state: QrState.Name, actions: QrActions) {
    Texts(stringResource(R.string.qr_name_title, state.name), stringResource(R.string.qr_name_text))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(actions.change, enabled = !state.busy) { Text(stringResource(R.string.qr_name_change)) }
        Button(actions.confirm, enabled = !state.busy) {
            if (state.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.qr_name_right))
        }
    }
}

@Composable
private fun FilesPage(state: QrState.Files, onOpen: () -> Unit) {
    Texts(stringResource(R.string.qr_files_title), stringResource(R.string.qr_files_text, state.name))
    Text(stringResource(R.string.qr_files_how), textAlign = TextAlign.Center)
    Button(onOpen) { Text(stringResource(R.string.qr_files_open)) }
}
