package io.github.wi_wissen.goldfish.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.files.Unsaved

class StartTile(val id: String, val label: String, val icon: ImageBitmap?)

data class StartState(
    val deviceName: String,
    val teacher: Boolean = false,
    val time: String = "",
    val date: String = "",
    val apps: List<StartTile> = emptyList(),
    val bookmarks: List<StartTile> = emptyList(),
    val kiosk: Boolean = false,
    val kioskUntil: String? = null,
    val lockMissing: Boolean = false,
    /** The accessibility service was on once and is off now. */
    val helpMissing: Boolean = false,
    /** Apps may notify, but Guppy does not hear of it. */
    val noticesMissing: Boolean = false,
    val classroom: Boolean = false,
    /** "Meine Dateien" is set up. */
    val files: Boolean = false,
    /** Who is signed in there, null: the guest. */
    val user: String? = null,
    val blocks: Set<Block> = emptySet(),
    /** The desktop mode can be chosen. */
    val desktop: Boolean = false,
    /** So many of the apps, from the first on, stand in the taskbar. */
    val pinned: Int = 5,
    val wallpaper: ImageBitmap? = null,
    val unsaved: Unsaved = Unsaved(),
    /** Files of the session before were lost. */
    val lost: Boolean = false,
)

class StartActions(
    val openApp: (String) -> Unit = {},
    val openPage: (String) -> Unit = {},
    val reset: () -> Unit = {},
    val admin: () -> Unit = {},
    val setLock: () -> Unit = {},
    val classroom: () -> Unit = {},
    val files: () -> Unit = {},
    val desktop: (Boolean) -> Unit = {},
    val saveAgain: () -> Unit = {},
    val lostSeen: () -> Unit = {},
)

@Composable
fun StartScreen(state: StartState, actions: StartActions) {
    var asking by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Brand.Navy, Brand.DeepNavy)))) {
        if (state.wallpaper != null) {
            Image(state.wallpaper, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            // The names under the apps must stay readable on every picture.
            Box(Modifier.fillMaxSize().background(Brand.DeepNavy.copy(alpha = 0.55f)))
        }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 32.dp, vertical = 24.dp)) {
            Head(state)
            if (state.lockMissing) Notice(R.string.start_lock_required, R.string.start_lock_set, actions.setLock)
            if (state.helpMissing) Notice(R.string.start_help_missing, R.string.admin_title, actions.admin)
            if (state.noticesMissing) Notice(R.string.start_notices_missing, R.string.admin_title, actions.admin)
            if (state.lost) LostSign(actions.lostSeen, Modifier.padding(top = 20.dp))
            UnsavedSign(state.unsaved, actions.saveAgain, Modifier.padding(top = 20.dp))
            if (state.classroom) ClassroomButton(actions.classroom)
            Tiles(state, actions, Modifier.weight(1f))
            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            ) {
                if (state.files) {
                    BarButton(painterResource(R.drawable.ic_folder), stringResource(if (state.user == null) R.string.files_sign_in else R.string.files_title), actions.files)
                    Spacer(Modifier.weight(1f))
                }
                if (state.desktop) BarButton(painterResource(R.drawable.ic_desktop), stringResource(R.string.desktop_open)) { actions.desktop(true) }
                BarButton(Icons.Filled.Refresh, stringResource(R.string.start_reset)) { asking = true }
                BarButton(Icons.Filled.Settings, stringResource(R.string.admin_title), actions.admin)
            }
        }
    }
    if (asking) {
        ResetDialog(state.unsaved.count, onDismiss = { asking = false }) {
            asking = false
            actions.reset()
        }
    }
}

@Composable
private fun Head(state: StartState) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.mark_dark), null, Modifier.size(56.dp))
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            Text(
                state.user ?: stringResource(if (state.teacher) R.string.start_teacher else R.string.start_guest),
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(state.deviceName, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.titleMedium)
                if (state.kiosk) KioskMark(state.kioskUntil)
                BlockMarks(state.blocks)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(state.time, color = Color.White, style = MaterialTheme.typography.displaySmall)
            Text(state.date, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun KioskMark(until: String?) {
    Surface(color = Brand.Amber, contentColor = Brand.DeepNavy, shape = RoundedCornerShape(50)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Lock, null, Modifier.size(16.dp))
            Text(
                if (until == null) stringResource(R.string.start_kiosk) else stringResource(R.string.start_kiosk_until, until),
                Modifier.padding(start = 6.dp),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
internal fun Notice(@StringRes text: Int, @StringRes button: Int, onClick: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(top = 20.dp),
        color = Brand.Amber,
        contentColor = Brand.DeepNavy,
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(text), Modifier.weight(1f), fontWeight = FontWeight.Medium)
            TextButton(onClick, colors = ButtonDefaults.textButtonColors(contentColor = Brand.DeepNavy)) {
                Text(stringResource(button))
            }
        }
    }
}

/** The most important thing on a teacher tablet. */
@Composable
private fun ClassroomButton(onClick: () -> Unit) {
    Surface(
        Modifier.padding(top = 24.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClick),
        color = Brand.Orange,
        contentColor = Brand.DeepNavy,
        shape = RoundedCornerShape(24.dp),
    ) {
        Row(Modifier.padding(horizontal = 24.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_apps), null, Modifier.size(32.dp))
            Text(stringResource(R.string.classroom), Modifier.padding(start = 16.dp), style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun Tiles(state: StartState, actions: StartActions, modifier: Modifier) {
    if (state.apps.isEmpty() && state.bookmarks.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.start_no_apps),
                Modifier.widthIn(max = 420.dp),
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
        }
        return
    }
    LazyVerticalGrid(
        GridCells.Adaptive(128.dp),
        modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        items(state.apps, key = { "app " + it.id }) { Tile(it) { actions.openApp(it.id) } }
        if (state.bookmarks.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    stringResource(R.string.start_bookmarks),
                    Modifier.padding(start = 12.dp, top = 12.dp),
                    color = Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            items(state.bookmarks) { Tile(it) { actions.openPage(it.id) } }
        }
    }
}

@Composable
private fun Tile(tile: StartTile, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (tile.icon != null) {
            Image(tile.icon, null, Modifier.size(72.dp))
        } else {
            Box(
                Modifier.size(72.dp).clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_web), null, Modifier.size(36.dp), tint = Brand.Amber)
            }
        }
        Text(
            tile.label,
            Modifier.padding(top = 8.dp),
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun BarButton(icon: ImageVector, text: String, onClick: () -> Unit) = BarButton(rememberVectorPainter(icon), text, onClick)

@Composable
private fun BarButton(icon: Painter, text: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick,
        colors = ButtonDefaults.filledTonalButtonColors(Color.White.copy(alpha = 0.14f), Color.White),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Icon(icon, null, Modifier.size(20.dp))
        Spacer(Modifier.size(8.dp))
        Text(text)
    }
}

@Composable
fun ResetDialog(unsaved: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Refresh, null) },
        title = { Text(stringResource(R.string.reset_ask_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.reset_ask_text))
                if (unsaved > 0) Text(pluralStringResource(R.plurals.reset_ask_unsaved, unsaved, unsaved), fontWeight = FontWeight.Medium)
            }
        },
        confirmButton = { Button(onConfirm) { Text(stringResource(R.string.start_reset)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
