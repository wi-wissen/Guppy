package io.github.wi_wissen.goldfish.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R

/** The start screen as a small school PC: taskbar at the bottom, start menu, bookmarks on the desktop. */
@Composable
fun DesktopScreen(state: StartState, actions: StartActions, menuOpen: Boolean = false, panelOpen: Boolean = false) {
    var menu by rememberSaveable { mutableStateOf(menuOpen) }
    var panel by rememberSaveable { mutableStateOf(panelOpen) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val outside = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
            .clickable(outside, null) { menu = false; panel = false },
    ) {
        if (state.backdrop != null) Image(state.backdrop.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Column(Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.bookmarks.take(MAX_BOOKMARKS).forEach { DesktopIcon(it) { actions.openPage(it.id) } }
            }
            Taskbar(state, actions, { menu = !menu; panel = false }, { panel = !panel; menu = false })
        }
        if (menu) {
            StartMenu(
                state,
                actions,
                Modifier.align(Alignment.BottomStart).windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 12.dp, bottom = 60.dp),
                reset = { asking = true },
            ) { menu = false }
        }
        if (panel) Panel(state, actions, Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(end = 12.dp, bottom = 60.dp)) { panel = false }
    }
    if (asking) {
        ResetDialog({ asking = false }) {
            asking = false
            actions.reset()
        }
    }
}

@Composable
private fun DesktopIcon(tile: StartTile, onClick: () -> Unit) {
    Column(
        Modifier.width(120.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.secondaryContainer, IconShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_web), null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Text(
            tile.label,
            Modifier.padding(top = 4.dp).background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f), RoundedCornerShape(8.dp)).padding(horizontal = 6.dp),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Taskbar(state: StartState, actions: StartActions, onMenu: () -> Unit, onPanel: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BarItem(stringResource(R.string.desktop_menu), onMenu) {
                Icon(painterResource(R.drawable.ic_apps), null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
            }
            if (state.files) {
                BarItem(stringResource(R.string.files_title), actions.files) {
                    Icon(painterResource(R.drawable.ic_folder), null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.secondary)
                }
            }
            if (state.classroom) {
                BarItem(stringResource(R.string.classroom), actions.classroom) {
                    Icon(painterResource(R.drawable.ic_tablet), null, Modifier.size(28.dp))
                }
            }
            state.apps.take(state.pinned).forEach { app ->
                BarItem(app.label, { actions.openApp(app.id) }) { AppIconView(app, state.themedIcons, Modifier.size(32.dp)) }
            }
            Spacer(Modifier.weight(1f))
            state.blocks.sorted().forEach {
                Icon(painterResource(it.icon()), stringResource(it.text()), Modifier.padding(horizontal = 5.dp).size(18.dp))
            }
            if (state.kiosk) Text(stringResource(R.string.start_kiosk), Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelLarge)
            // A green dot for a signed-in person and a grey one for the guest, as in Goldfish OS.
            Row(
                Modifier.fillMaxHeight().clip(RoundedCornerShape(8.dp)).clickable(state.files, role = Role.Button, onClick = actions.files).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).background(if (state.user != null) Color(0xFF33D17A) else Color(0xFF9A9996), CircleShape))
                Text(state.user ?: stringResource(if (state.teacher) R.string.start_teacher else R.string.start_guest), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge)
            }
            val open = stringResource(R.string.controls_open, state.time)
            Column(
                Modifier.fillMaxHeight().clip(RoundedCornerShape(8.dp)).semantics { contentDescription = open }
                    .clickable(role = Role.Button, onClick = onPanel).padding(horizontal = 8.dp),
                Arrangement.Center,
                Alignment.End,
            ) {
                Text(state.time, style = MaterialTheme.typography.labelLarge)
                Text(state.date, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** Above the clock, where a computer has it too. */
@Composable
private fun Panel(state: StartState, actions: StartActions, modifier: Modifier, close: () -> Unit) {
    val inside = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    BackHandler(onBack = close)
    Surface(
        modifier.width(380.dp).clickable(inside, null) { },
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 8.dp,
    ) {
        Column {
            ControlsPane(state.controls, actions.controls, Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(20.dp))
            if (state.settings) {
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 8.dp, vertical = 4.dp), Arrangement.End) {
                    MenuButton(painterResource(R.drawable.ic_settings), R.string.settings_title) { close(); actions.settings() }
                }
            }
        }
    }
}

@Composable
private fun BarItem(label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.padding(horizontal = 2.dp).size(48.dp).clip(RoundedCornerShape(10.dp)).semantics { contentDescription = label }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun StartMenu(state: StartState, actions: StartActions, modifier: Modifier, reset: () -> Unit, close: () -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val found = state.apps.filter { it.label.contains(search.trim(), ignoreCase = true) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun open(id: String) {
        close()
        actions.openApp(id)
    }
    val inside = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Surface(
        modifier.width(560.dp).clickable(inside, null) { },
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 8.dp,
    ) {
        Column {
            OutlinedTextField(
                search,
                { search = it },
                Modifier.fillMaxWidth().padding(16.dp).focusRequester(focus),
                placeholder = { Text(stringResource(R.string.desktop_search)) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { found.firstOrNull()?.let { open(it.id) } }),
            )
            LazyVerticalGrid(GridCells.Adaptive(96.dp), Modifier.fillMaxWidth().heightIn(max = 380.dp).padding(horizontal = 12.dp)) {
                items(found, key = { it.id }) { app ->
                    Column(
                        Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { open(app.id) }.padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AppIconView(app, state.themedIcons, Modifier.size(44.dp))
                        Text(app.label, Modifier.padding(top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            FlowRow(
                Modifier.fillMaxWidth().padding(top = 8.dp).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MenuButton(painterResource(R.drawable.ic_tablet), R.string.desktop_leave) { close(); actions.desktop(false) }
                if (state.settings) {
                    MenuButton(painterResource(R.drawable.ic_settings), R.string.settings_title) { close(); actions.settings() }
                } else {
                    MenuButton(painterResource(R.drawable.ic_admin), R.string.admin_title) { close(); actions.admin() }
                }
                MenuButton(rememberVectorPainter(Icons.Filled.Refresh), R.string.start_reset) { close(); reset() }
            }
        }
    }
}

@Composable
private fun MenuButton(icon: Painter, text: Int, onClick: () -> Unit) {
    TextButton(onClick) {
        Icon(icon, null, Modifier.size(18.dp))
        Text(stringResource(text), Modifier.padding(start = 8.dp))
    }
}

private const val MAX_BOOKMARKS = 6
