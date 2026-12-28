package io.github.wi_wissen.goldfish.setup.qr

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R

class QrActions(
    val enter: (code: String) -> Unit = {},
    val place: (room: String, number: String) -> Unit = { _, _ -> },
    val confirm: () -> Unit = {},
    val change: () -> Unit = {},
    val openFilesPage: () -> Unit = {},
    val useUsb: () -> Unit = {},
)

/** What is typed. Not saveable on purpose: the code opens the admin password, it must not land in the saved state. */
class QrInput {
    var code by mutableStateOf("")
    var room by mutableStateOf("")
    var number by mutableStateOf("")
    private var filled: QrState.Place? = null

    /** What the QR code says, or what was typed before. */
    fun fill(place: QrState.Place) {
        if (place === filled) return // the page was only built anew
        filled = place
        room = place.room
        number = place.number
    }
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
                    is QrState.Code -> CodePage(state, input.code, { input.code = it }) { actions.enter(input.code) }
                    is QrState.Place -> {
                        LaunchedEffect(state) { input.fill(state) }
                        PlacePage(state, input) { actions.place(input.room, input.number) }
                    }
                    is QrState.Failed -> FailedPage(state)
                    QrState.Reading -> CircularProgressIndicator()
                    is QrState.Name -> NamePage(state, actions)
                    is QrState.Files -> FilesPage(state, actions.openFilesPage)
                    QrState.Done -> Texts(stringResource(R.string.qr_title), stringResource(R.string.qr_ending))
                }
                if (state is QrState.Files || state is QrState.Place || state is QrState.Failed || state is QrState.Code && !state.busy) {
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
private fun CodePage(state: QrState.Code, code: String, onCode: (String) -> Unit, onNext: () -> Unit) {
    val ready = !state.busy && code.isNotBlank()
    Texts(stringResource(R.string.qr_title), stringResource(R.string.qr_code_text))
    OutlinedTextField(
        code,
        onCode,
        Modifier.fillMaxWidth(),
        enabled = !state.busy,
        label = { Text(stringResource(R.string.qr_code)) },
        placeholder = { Text("ABCDE-12345") },
        singleLine = true,
        isError = state.wrong,
        supportingText = if (state.wrong) ({ Text(stringResource(R.string.qr_wrong_code)) }) else null,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false, KeyboardType.Ascii, ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (ready) onNext() }),
    )
    Button(onNext, enabled = ready) {
        if (state.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.qr_next))
    }
}

/** The words of Goldfish's installer. */
@Composable
private fun PlacePage(state: QrState.Place, input: QrInput, onNext: () -> Unit) {
    val ready = input.room.isNotBlank() && input.number.isNotBlank()
    Texts(stringResource(R.string.qr_title), stringResource(R.string.qr_place_text))
    val field = @Composable { modifier: Modifier, value: String, onValue: (String) -> Unit, label: Int, example: String, isLast: Boolean ->
        OutlinedTextField(
            value,
            onValue,
            modifier,
            label = { Text(stringResource(label)) },
            placeholder = { Text(example) },
            singleLine = true,
            isError = state.wrong,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, KeyboardType.Ascii, if (isLast) ImeAction.Done else ImeAction.Next),
            keyboardActions = KeyboardActions(onDone = { if (ready) onNext() }),
        )
    }
    val room = @Composable { modifier: Modifier -> field(modifier, input.room, { input.room = it }, R.string.device_room, "r204", false) }
    val number = @Composable { modifier: Modifier -> field(modifier, input.number, { input.number = it }, R.string.device_number, "07", true) }
    BoxWithConstraints {
        // One below the other, the keyboard of a tablet covers the second. Side by side needs room for large text.
        if (maxWidth / LocalDensity.current.fontScale >= 360.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                room(Modifier.weight(1f))
                number(Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                room(Modifier.fillMaxWidth())
                number(Modifier.fillMaxWidth())
            }
        }
    }
    Text(
        stringResource(if (state.wrong) R.string.qr_wrong_place else R.string.qr_number_hint),
        Modifier.semantics { if (state.wrong) liveRegion = LiveRegionMode.Assertive },
        color = if (state.wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
    )
    Button(onNext, enabled = ready) { Text(stringResource(R.string.qr_next)) }
}

@Composable
private fun FailedPage(state: QrState.Failed) {
    Texts(stringResource(R.string.qr_title), stringResource(if (state.problems.isEmpty()) R.string.qr_unreadable else R.string.qr_bad_files))
    val german = LocalConfiguration.current.locales[0].language == "de"
    state.problems.forEach { Text(if (german) it.de else it.en, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium) }
}

@Composable
private fun NamePage(state: QrState.Name, actions: QrActions) {
    Texts(stringResource(R.string.qr_name_title, state.name), stringResource(if (state.busy) R.string.qr_ending else R.string.qr_name_text))
    if (state.busy) {
        CircularProgressIndicator()
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(actions.change) { Text(stringResource(R.string.qr_name_change)) }
            Button(actions.confirm) { Text(stringResource(R.string.qr_name_right)) }
        }
    }
}

@Composable
private fun FilesPage(state: QrState.Files, onOpen: () -> Unit) {
    Texts(stringResource(R.string.qr_files_title), stringResource(R.string.qr_files_text, state.name))
    Text(stringResource(R.string.qr_files_how), textAlign = TextAlign.Center)
    Button(onOpen) { Text(stringResource(R.string.qr_files_open)) }
}
