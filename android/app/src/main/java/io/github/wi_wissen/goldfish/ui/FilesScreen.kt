package io.github.wi_wissen.goldfish.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.files.Unsaved

/** [plain]: the password travels readable through the network. */
class ServiceChoice(val name: String, val plain: Boolean)

class SignInState(
    val services: List<ServiceChoice>,
    val busy: Boolean = false,
    /** A sentence for people. */
    val problem: String? = null,
    val locked: Boolean = false,
)

/**
 * "Klassenraum" for somebody without a teacher's rights: says who may open it and leads to the sign-in. [user]: who is
 * signed in and is no teacher. An admin finds the device setup here, which asks for its password.
 */
@Composable
fun TeacherSignInScreen(user: String?, onSignIn: () -> Unit, onAdmin: () -> Unit, onClose: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Image(painterResource(R.drawable.mark), null, Modifier.size(88.dp))
            Text(stringResource(R.string.classroom), style = MaterialTheme.typography.headlineMedium)
            Text(
                if (user == null) stringResource(R.string.teacher_sign_in_text) else stringResource(R.string.teacher_sign_in_other, user),
                Modifier.widthIn(max = 420.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(onSignIn) { Text(stringResource(if (user == null) R.string.teacher_sign_in else R.string.files_title)) }
            TextButton(onAdmin) { Text(stringResource(R.string.admin_title)) }
            TextButton(onClose) { Text(stringResource(R.string.close)) }
        }
    }
}

/** A teacher tablet that has the school's key from the school server only: the admin password opens it once. */
@Composable
fun UnlockKeyScreen(checking: Boolean, message: LoginMessage?, onClose: () -> Unit, onOpen: (String) -> Unit) {
    // Not saveable on purpose, as on the sign-in of the admin.
    var password by remember { mutableStateOf("") }
    LaunchedEffect(message) { if (message != null) password = "" }
    val ready = password.isNotEmpty() && !checking && message !is LoginMessage.Wait
    val open = { if (ready) onOpen(password) }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Image(painterResource(R.drawable.mark), null, Modifier.size(88.dp))
            Text(stringResource(R.string.classroom), style = MaterialTheme.typography.headlineMedium)
            Text(
                stringResource(R.string.unlock_key_text),
                Modifier.widthIn(max = 420.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            PasswordField(
                password,
                { password = it },
                stringResource(R.string.login_password),
                Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                error = when (message) {
                    is LoginMessage.Wait -> stringResource(R.string.login_wait, message.time)
                    LoginMessage.Wrong -> stringResource(R.string.login_wrong)
                    null -> null
                },
                enabled = !checking,
                onDone = open,
            )
            Button(open, enabled = ready) { Text(stringResource(if (checking) R.string.unlock_key_busy else R.string.login_open)) }
            TextButton(onClose) { Text(stringResource(R.string.close)) }
        }
    }
}

/** A teacher whose drives do not answer. The classroom is open, so signing out must stay possible. */
@Composable
fun WithoutDrivesScreen(user: String, problem: String?, onClose: () -> Unit, onTablet: (() -> Unit)? = null, onSignOut: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Image(painterResource(R.drawable.mark), null, Modifier.size(88.dp))
            Text(user, style = MaterialTheme.typography.headlineMedium)
            Text(
                problem ?: stringResource(R.string.without_drives),
                Modifier.widthIn(max = 420.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(onClose) { Text(stringResource(R.string.without_drives_go_on)) }
            if (onTablet != null) TextButton(onTablet) { Text(stringResource(R.string.files_tablet)) }
            TextButton(onSignOut) { Text(stringResource(R.string.files_sign_out)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignInScreen(state: SignInState, onLater: () -> Unit, onTablet: (() -> Unit)? = null, onSignIn: (Int, String, CharArray) -> Unit) {
    var service by rememberSaveable { mutableStateOf(0) }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") } // not saveable: it stays in memory only
    val ready = user.isNotBlank() && password.isNotEmpty() && !state.busy && !state.locked
    val signIn = {
        if (ready) {
            onSignIn(service, user.trim(), password.toCharArray())
            password = ""
        }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(painterResource(R.drawable.mark), null, Modifier.size(88.dp))
            Text(stringResource(R.string.files_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                stringResource(R.string.files_intro),
                Modifier.padding(top = 8.dp, bottom = 24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.services.size > 1) {
                    var open by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(open, { open = it }) {
                        OutlinedTextField(
                            state.services[service].name,
                            {},
                            Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                            readOnly = true,
                            label = { Text(stringResource(R.string.files_service)) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
                        )
                        DropdownMenu(open, { open = false }, Modifier.exposedDropdownSize()) {
                            state.services.forEachIndexed { index, choice ->
                                DropdownMenuItem({ Text(choice.name) }, { service = index; open = false })
                            }
                        }
                    }
                }
                OutlinedTextField(
                    user,
                    { user = it },
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.files_user)) },
                    singleLine = true,
                    enabled = !state.busy && !state.locked,
                    keyboardOptions = ExactName,
                )
                PasswordField(
                    password,
                    { password = it },
                    stringResource(R.string.wifi_password),
                    Modifier.fillMaxWidth(),
                    hint = stringResource(R.string.files_not_kept),
                    error = if (state.locked) stringResource(R.string.files_locked) else state.problem,
                    enabled = !state.busy && !state.locked,
                    onDone = signIn,
                )
                if (state.services.getOrNull(service)?.plain == true) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Warning, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.secondary)
                        Text(stringResource(R.string.files_plain), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
                Button(signIn, Modifier.fillMaxWidth(), enabled = ready) {
                    if (state.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.files_sign_in))
                }
                TextButton(onLater, Modifier.fillMaxWidth()) { Text(stringResource(R.string.files_later)) }
                if (onTablet != null) TextButton(onTablet, Modifier.fillMaxWidth()) { Text(stringResource(R.string.files_tablet)) }
            }
        }
    }
}

/** After a first password from the school. */
@Composable
fun NewPasswordScreen(busy: Boolean, problem: String?, onCancel: () -> Unit, onSave: (CharArray) -> Unit) {
    var password by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var checked by remember { mutableStateOf(false) }
    val wrong = when {
        !checked -> problem
        password.length < MIN_PASSWORD -> stringResource(R.string.new_password_short)
        password != repeated -> stringResource(R.string.new_password_differ)
        else -> problem
    }
    val save = {
        checked = true
        if (password.length >= MIN_PASSWORD && password == repeated && !busy) onSave(password.toCharArray())
    }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(stringResource(R.string.new_password_title), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.new_password_text), Modifier.padding(top = 8.dp, bottom = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PasswordField(password, { password = it }, stringResource(R.string.new_password_title), Modifier.fillMaxWidth(), hint = stringResource(R.string.new_password_short), enabled = !busy)
                PasswordField(repeated, { repeated = it }, stringResource(R.string.new_password_repeat), Modifier.fillMaxWidth(), error = wrong, enabled = !busy, onDone = save)
                Button(save, Modifier.fillMaxWidth(), enabled = !busy && password.isNotEmpty()) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.new_password_save))
                }
                TextButton(onCancel, Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

private const val MIN_PASSWORD = 8

/** One line of the list. [problem] marks a drive that could not be connected. */
class FileRow(val id: String, val name: String, val folder: Boolean, val detail: String = "", val problem: Boolean = false)

data class FolderState(
    /** Null: the list of the drives. */
    val title: String? = null,
    val user: String = "",
    val rows: List<FileRow> = emptyList(),
    val loading: Boolean = false,
    val problem: Int? = null,
    /** Choosing a place for "In Meine Dateien speichern" instead of opening files. */
    val saving: Boolean = false,
    val signingOut: Boolean = false,
    val unsaved: Unsaved = Unsaved(),
)

interface FolderActions {
    fun close() = Unit
    fun up() = Unit
    fun open(row: FileRow) = Unit
    fun newFolder(name: String) = Unit
    fun addFile() = Unit
    fun saveHere() = Unit
    fun signOut() = Unit
    fun saveAgain() = Unit
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderScreen(state: FolderState, actions: FolderActions, messages: SnackbarHostState = remember { SnackbarHostState() }) {
    var naming by rememberSaveable { mutableStateOf(false) }
    val inFolder = state.title != null
    Scaffold(
        snackbarHost = { SnackbarHost(messages) },
        floatingActionButton = { if (inFolder && !state.saving) AddButton({ naming = true }, actions::addFile) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(state.title ?: stringResource(if (state.saving) R.string.files_save else R.string.files_title), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(R.string.files_signed_in, state.user),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                },
                navigationIcon = {
                    val label = stringResource(if (inFolder) R.string.files_folder_up else R.string.close)
                    IconButton(if (inFolder) actions::up else actions::close, Modifier.semantics { contentDescription = label }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                    }
                },
                actions = {
                    if (inFolder && state.saving) {
                        TextButton({ naming = true }) { Text(stringResource(R.string.files_new_folder)) }
                        Button(actions::saveHere, Modifier.padding(horizontal = 12.dp), enabled = !state.loading) { Text(stringResource(R.string.files_save_here)) }
                    } else if (!inFolder && !state.saving) {
                        TextButton(actions::signOut, enabled = !state.signingOut) {
                            Text(stringResource(if (state.signingOut) R.string.files_signing_out else R.string.files_sign_out))
                        }
                    }
                },
            )
        },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            UnsavedSign(state.unsaved, actions::saveAgain, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            val note = state.problem ?: R.string.files_empty.takeIf { state.rows.isEmpty() && !state.loading }
            if (note != null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(note), Modifier.padding(32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) { // the last line stays free of the button
                    items(state.rows, key = { it.id }) { FileLine(it, state.saving) { actions.open(it) } }
                }
            }
        }
    }
    if (naming) {
        NameDialog({ naming = false }) {
            naming = false
            actions.newFolder(it)
        }
    }
}

@Composable
private fun FileLine(row: FileRow, saving: Boolean, onClick: () -> Unit) {
    // While a place is being chosen, files are only there for orientation.
    val usable = !row.problem && (row.folder || !saving)
    val faint = if (usable) 1f else 0.5f
    ListItem(
        headlineContent = { Text(row.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = Modifier.clickable(enabled = usable, role = Role.Button, onClick = onClick).padding(horizontal = 8.dp),
        supportingContent = if (row.detail.isEmpty()) null else { { Text(row.detail) } },
        leadingContent = {
            Icon(
                painterResource(if (row.folder) R.drawable.ic_folder else R.drawable.ic_file),
                null,
                Modifier.size(28.dp),
                tint = if (row.problem) MaterialTheme.colorScheme.outline else if (row.folder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            headlineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = faint),
        ),
    )
}

/** What Android's file apps have at this place: one round button for everything new. */
@Composable
private fun AddButton(newFolder: () -> Unit, addFile: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        val label = stringResource(R.string.files_new)
        FloatingActionButton({ open = true }, Modifier.semantics { contentDescription = label }) { Icon(Icons.Filled.Add, null) }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.large) {
            DropdownMenuItem({ Text(stringResource(R.string.files_new_folder)) }, { open = false; newFolder() }, leadingIcon = { Icon(painterResource(R.drawable.ic_folder), null, Modifier.size(24.dp)) })
            DropdownMenuItem({ Text(stringResource(R.string.files_upload)) }, { open = false; addFile() }, leadingIcon = { Icon(painterResource(R.drawable.ic_file), null, Modifier.size(24.dp)) })
        }
    }
}

@Composable
private fun NameDialog(close: () -> Unit, create: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.files_new_folder)) },
        text = { OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.files_new_folder_name)) }, singleLine = true) },
        confirmButton = { Button({ create(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.files_create)) } },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Transfers take longer than the sign-out waits. */
@Composable
fun StillOpenDialog(failed: Boolean, back: () -> Unit, force: () -> Unit) {
    AlertDialog(
        onDismissRequest = back,
        title = { Text(stringResource(R.string.files_not_out)) },
        text = { Text(stringResource(if (failed) R.string.files_not_out_failed else R.string.files_not_out_text)) },
        confirmButton = {
            Button(force, colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)) {
                Text(stringResource(R.string.files_force))
            }
        },
        dismissButton = { TextButton(back) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Before the sign-out. Afterwards nobody is asked any more: whoever comes next must not find anything. */
@Composable
fun SignOutDialog(back: () -> Unit, signOut: () -> Unit) {
    AlertDialog(
        onDismissRequest = back,
        title = { Text(stringResource(R.string.sign_out_title)) },
        text = { Text(stringResource(R.string.sign_out_text)) },
        confirmButton = { Button(signOut) { Text(stringResource(R.string.files_sign_out)) } },
        dismissButton = { TextButton(back) { Text(stringResource(R.string.cancel)) } },
    )
}
