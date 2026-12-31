package io.github.wi_wissen.goldfish.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.accounts.AccountProblem
import io.github.wi_wissen.goldfish.accounts.Accounts

internal fun AccountProblem.text() = when (this) {
    AccountProblem.TOO_MANY -> R.string.accounts_too_many
    AccountProblem.NO_SPACE -> R.string.accounts_no_space
    AccountProblem.PASSWORD -> R.string.accounts_password_refused
    AccountProblem.REFUSED -> R.string.accounts_refused
}

/**
 * "Wer meldet sich an?", at the start and after signing out. The password of an account is asked by Android. [opening]: the
 * account Android is changing to, which can take some seconds.
 */
@Composable
fun ChooseAccountScreen(accounts: List<String>, onShared: () -> Unit, onAccount: (Int) -> Unit, onAdmin: () -> Unit, opening: Int? = null) = AlwaysDark {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(colors.surface).windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.Center) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(24.dp).widthIn(max = 480.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!isLow()) Image(painterResource(R.drawable.mark_dark), null, Modifier.size(96.dp))
            Text(
                stringResource(R.string.accounts_choose),
                Modifier.padding(bottom = 12.dp).semantics { heading() },
                color = colors.onSurface,
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Person(stringResource(R.string.accounts_shared), locked = false, opens = false, enabled = opening == null, onShared)
            accounts.forEachIndexed { at, name -> Person(name, locked = true, opens = at == opening, enabled = opening == null) { onAccount(at) } }
            TextButton(onAdmin, Modifier.padding(top = 12.dp), enabled = opening == null) { Text(stringResource(R.string.admin_title)) }
        }
    }
}

@Composable
private fun Person(name: String, locked: Boolean, opens: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick, Modifier.fillMaxWidth(), enabled, shape = RoundedCornerShape(28.dp), color = colors.surfaceContainerHigh) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).background(colors.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_person), null, tint = colors.onSecondaryContainer)
            }
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (opens) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp) else if (locked) Icon(Icons.Filled.Lock, null, tint = colors.onSurfaceVariant)
        }
    }
}

/** The page "Benutzer" of the device setup. */
@Composable
internal fun UsersPage(accounts: List<String>, hasMain: Boolean, actions: AdminActions, messages: SnackbarHostState) {
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val run = rememberAction()
    val removed = stringResource(R.string.accounts_removed)
    Text(stringResource(R.string.accounts_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
    NeedsMain(hasMain, actions)
    Group {
        ActionRow(stringResource(R.string.accounts_shared), stringResource(R.string.accounts_shared_hint)) { }
        accounts.forEach { name ->
            ActionRow(name, stringResource(R.string.accounts_own_hint)) {
                OutlinedButton({ removing = name }, enabled = !busy && hasMain) { Text(stringResource(R.string.remove)) }
            }
        }
    }
    Text(stringResource(R.string.accounts_new), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
    NewUser(accounts, hasMain, actions, messages)
    removing?.let { name ->
        AlertDialog(
            onDismissRequest = { removing = null },
            icon = { Icon(Icons.Filled.Warning, null) },
            title = { Text(stringResource(R.string.accounts_remove_ask, name)) },
            text = { Text(stringResource(R.string.accounts_remove_text)) },
            confirmButton = {
                Button(
                    {
                        removing = null
                        busy = true
                        run {
                            try {
                                messages.showSnackbar(actions.removeAccount(name) ?: removed)
                            } finally {
                                busy = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError),
                ) { Text(stringResource(R.string.remove)) }
            },
            dismissButton = { TextButton({ removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun NewUser(accounts: List<String>, hasMain: Boolean, actions: AdminActions, messages: SnackbarHostState) {
    var name by rememberSaveable { mutableStateOf("") }
    // Not saveable on purpose, as on the sign-in of the admin.
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val run = rememberAction()
    val added = stringResource(R.string.accounts_added)
    val shared = stringResource(R.string.accounts_shared)
    val wanted = name.trim()
    val taken = (accounts + shared).any { it.equals(wanted, ignoreCase = true) }
    val differs = again.isNotEmpty() && again != password
    Group {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                name,
                { name = it.take(NAME_LENGTH) },
                Modifier.fillMaxWidth(),
                enabled = !busy && hasMain,
                label = { Text(stringResource(R.string.accounts_name)) },
                singleLine = true,
                isError = taken,
                supportingText = if (taken) ({ Text(stringResource(R.string.accounts_taken)) }) else null,
            )
            PasswordField(password, { password = it }, stringResource(R.string.accounts_password), Modifier.fillMaxWidth(), hint = stringResource(R.string.accounts_password_hint), enabled = !busy && hasMain)
            PasswordField(
                again,
                { again = it },
                stringResource(R.string.accounts_again),
                Modifier.fillMaxWidth(),
                error = if (differs) stringResource(R.string.accounts_differ) else null,
                enabled = !busy && hasMain,
            )
            Row(Modifier.fillMaxWidth(), Arrangement.End) {
                Button(
                    {
                        busy = true
                        run {
                            val problem = try {
                                actions.addAccount(wanted, password)
                            } finally {
                                busy = false
                            }
                            if (problem == null) name = ""
                            password = ""
                            again = ""
                            messages.showSnackbar(problem ?: added)
                        }
                    },
                    enabled = !busy && hasMain && wanted.isNotEmpty() && !taken && password.length >= Accounts.SHORTEST && again == password,
                ) { Text(stringResource(if (busy) R.string.accounts_adding else R.string.accounts_add)) }
            }
        }
    }
}

private const val NAME_LENGTH = 40
