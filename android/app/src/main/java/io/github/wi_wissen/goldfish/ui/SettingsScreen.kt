package io.github.wi_wissen.goldfish.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.config.Versions
import io.github.wi_wissen.goldfish.controls.ControlsState

/** The entries of "Einstellungen". [ADMIN] is no page of this one, it opens "Geräte-Einrichtung". */
enum class SettingsSection(val title: Int, val icon: Int) {
    ACCOUNT(R.string.settings_account, R.drawable.ic_person),
    CONTROLS(R.string.controls_title, R.drawable.ic_tune),
    LOOK(R.string.look_title, R.drawable.ic_palette),
    RESET(R.string.start_reset, R.drawable.ic_reset),
    ABOUT(R.string.settings_about, R.drawable.ic_info),
    ADMIN(R.string.admin_title, R.drawable.ic_admin),
    ;

    /** [account]: in a further account of the tablet, which has no reset and no device setup. */
    fun isThere(files: Boolean, account: Boolean = false) = when (this) {
        ACCOUNT -> files || account
        RESET, ADMIN -> !account
        else -> true
    }
}

data class SettingsState(
    /** "Meine Dateien" is set up. */
    val files: Boolean = false,
    /** Null: the guest. */
    val user: String? = null,
    /** A further account of the tablet, [user] is its name. */
    val account: Boolean = false,
    val signingOut: Boolean = false,
    val deviceName: String = "",
    val room: String = "",
    val model: String = "",
    val versions: Versions = Versions.NONE,
    val searching: Boolean = false,
    /** A teacher leads a lesson on this tablet. */
    val inLesson: Boolean = false,
    val controls: ControlsState = ControlsState(),
    /** See [AppearanceState.canBeDark]. */
    val canBeDark: Boolean = true,
    /** So many files are not on the drive yet. */
    val unsaved: Int = 0,
)

class SettingsActions(
    val close: () -> Unit = {},
    val files: () -> Unit = {},
    val signOut: () -> Unit = {},
    val reset: () -> Unit = {},
    val admin: () -> Unit = {},
    val search: () -> Unit = {},
    val controls: ControlsActions = ControlsActions(),
)

/** A list and beside it the chosen page, as Android's own settings have it; in portrait one after the other. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsState,
    actions: SettingsActions,
    messages: SnackbarHostState = remember { SnackbarHostState() },
    start: SettingsSection? = null,
    look: @Composable () -> Unit,
) {
    // What was stored before the app died counts only for the page asked for then.
    var chosen by key(start?.name) { rememberSaveable { mutableStateOf(start) } }
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
        val wide = maxWidth >= 840.dp
        val open = chosen ?: SettingsSection.CONTROLS.takeIf { wide }
        val back = { if (wide || chosen == null) actions.close() else chosen = null }
        BackHandler(enabled = !wide && chosen != null) { chosen = null }
        Scaffold(
            snackbarHost = { SnackbarHost(messages) },
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            topBar = {
                TopAppBar(
                    title = {
                        val title = if (wide || open == null) R.string.settings_title else open.title
                        Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMediumEmphasized)
                    },
                    navigationIcon = {
                        val label = stringResource(if (wide || chosen == null) R.string.close else R.string.settings_title)
                        IconButton(back, Modifier.semantics { contentDescription = label }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                    },
                    colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                )
            },
        ) { inner ->
            val choose = { section: SettingsSection -> if (section == SettingsSection.ADMIN) actions.admin() else chosen = section }
            Row(Modifier.fillMaxSize().padding(inner)) {
                if (wide || open == null) {
                    Entries(state, open.takeIf { wide }, if (wide) Modifier.width(380.dp) else Modifier.fillMaxWidth(), choose)
                }
                if (open != null) {
                    // Each page begins at its top.
                    key(open) {
                        Surface(
                            Modifier.weight(1f).fillMaxHeight().padding(start = if (wide) 8.dp else 16.dp, end = 16.dp, bottom = 16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.extraLarge,
                        ) {
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Column(Modifier.widthIn(max = 760.dp).fillMaxWidth(), Arrangement.spacedBy(20.dp)) { Page(open, state, actions, wide, look) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Entries(state: SettingsState, open: SettingsSection?, modifier: Modifier, choose: (SettingsSection) -> Unit) {
    val groups = listOf(
        listOf(SettingsSection.ACCOUNT),
        listOf(SettingsSection.CONTROLS, SettingsSection.LOOK),
        listOf(SettingsSection.RESET, SettingsSection.ABOUT, SettingsSection.ADMIN),
    ).map { group -> group.filter { it.isThere(state.files, state.account) } }.filter { it.isNotEmpty() }
    Column(modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp), Arrangement.spacedBy(20.dp)) {
        groups.forEach { group ->
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                group.forEachIndexed { at, section ->
                    SegmentedListItem(
                        selected = section == open,
                        onClick = { choose(section) },
                        shapes = ListItemDefaults.segmentedShapes(at, group.size),
                        colors = ListItemDefaults.segmentedColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        leadingContent = {
                            Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(painterResource(section.icon), null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        },
                        supportingContent = { Text(hint(section, state)) },
                    ) { Text(stringResource(section.title), style = MaterialTheme.typography.titleMediumEmphasized) }
                }
            }
        }
    }
}

@Composable
private fun hint(section: SettingsSection, state: SettingsState): String = when (section) {
    SettingsSection.ACCOUNT -> state.user ?: stringResource(R.string.settings_account_guest)
    SettingsSection.CONTROLS -> stringResource(R.string.controls_hint)
    SettingsSection.LOOK -> stringResource(if (state.canBeDark) R.string.settings_look else R.string.settings_look_light)
    SettingsSection.RESET -> stringResource(R.string.settings_reset)
    SettingsSection.ABOUT -> stringResource(R.string.settings_about_hint)
    SettingsSection.ADMIN -> stringResource(R.string.settings_admin)
}

@Composable
private fun Page(section: SettingsSection, state: SettingsState, actions: SettingsActions, titled: Boolean, look: @Composable () -> Unit) {
    if (titled) Text(stringResource(section.title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmallEmphasized)
    when (section) {
        SettingsSection.ACCOUNT -> if (state.user == null) {
            Simple(stringResource(R.string.settings_account_text_guest), stringResource(R.string.files_sign_in), actions.files)
        } else {
            Text(stringResource(R.string.files_signed_in, state.user), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(actions.signOut, ButtonDefaults.shapes(), enabled = !state.signingOut) {
                    Text(stringResource(if (state.signingOut) R.string.files_signing_out else R.string.files_sign_out))
                }
                if (state.files) FilledTonalButton(actions.files, ButtonDefaults.shapes()) { Text(stringResource(R.string.files_title)) }
            }
        }
        SettingsSection.CONTROLS -> ControlsPane(state.controls, actions.controls)
        SettingsSection.LOOK -> look()
        SettingsSection.RESET -> {
            var asking by rememberSaveable { mutableStateOf(false) }
            Simple(stringResource(R.string.reset_ask_text), stringResource(R.string.start_reset)) { asking = true }
            if (asking) {
                ResetDialog(state.unsaved, { asking = false }) {
                    asking = false
                    actions.reset()
                }
            }
        }
        SettingsSection.ABOUT -> Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            val facts = listOf(
                R.string.device_name to state.deviceName, R.string.device_room to state.room, R.string.device_model to state.model,
            ).filter { it.second.isNotEmpty() }
            facts.forEach { (label, value) ->
                Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.small) {
                    Column(Modifier.semantics(mergeDescendants = true) { }.padding(horizontal = 20.dp, vertical = 14.dp)) {
                        Text(stringResource(label), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        Text(value, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.small) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(16.dp)) {
                    VersionLines(state.versions)
                    Button(actions.search, ButtonDefaults.shapes(), enabled = !state.searching && !state.inLesson) {
                        Text(stringResource(if (state.searching) R.string.apps_checking else R.string.apps_check))
                    }
                    Text(
                        stringResource(if (state.inLesson) R.string.update_not_in_lesson else R.string.update_search_hint),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        SettingsSection.ADMIN -> Unit
    }
}

@Composable
private fun Simple(text: String, button: String, onClick: () -> Unit) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    Button(onClick, ButtonDefaults.shapes()) { Text(button) }
}
