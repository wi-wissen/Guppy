package io.github.wi_wissen.goldfish.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.look.Backdrop

/** [mark]: the drawing of the icon in one colour. */
class StartTile(val id: String, val label: String, val icon: ImageBitmap?, val mark: ImageBitmap? = null)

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
    val backdrop: Backdrop? = null,
    /** "Darstellung" can be chosen. */
    val appearance: Boolean = false,
    val themedIcons: Boolean = false,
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
    val appearance: () -> Unit = {},
)

@Composable
fun StartScreen(state: StartState, actions: StartActions) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        if (state.backdrop != null) Image(state.backdrop.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Column(Modifier.fillMaxSize()) {
            Head(state)
            if (state.lockMissing) LockMissing(actions.setLock, Modifier.windowInsetsPadding(sides))
            if (state.classroom) ClassroomButton(actions.classroom, Modifier.windowInsetsPadding(sides))
            Box(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(sides).padding(horizontal = 24.dp), contentAlignment = Alignment.BottomCenter) {
                Tiles(state, actions)
            }
            Bar(state, actions, Modifier.align(Alignment.CenterHorizontally).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
                asking = true
            }
        }
    }
    if (asking) {
        ResetDialog(onDismiss = { asking = false }) {
            asking = false
            actions.reset()
        }
    }
}

/** Name and clock on the wallpaper itself. A veil makes them readable where the picture alone does not. */
@Composable
private fun Head(state: StartState) {
    val ink = state.backdrop?.ink
    val color = if (ink == null) MaterialTheme.colorScheme.onSurface else if (ink.black) Color.Black else Color.White
    val veil = (if (ink?.black == true) Color.White else Color.Black).copy(alpha = ink?.veil ?: 0f)
    // Large text on a narrow screen: the clock goes below the name.
    val stacked = LocalDensity.current.fontScale > 1.3f && LocalWindowInfo.current.containerDpSize.width < 840.dp
    val clock: @Composable () -> Unit = {
        Text(state.time, color = color, style = MaterialTheme.typography.displayMediumEmphasized)
        Text(state.date, color = color, style = MaterialTheme.typography.titleMedium)
    }
    Row(
        Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to veil, 0.6f to veil, 1f to veil.copy(alpha = 0f)))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(72.dp).background(MaterialTheme.colorScheme.secondaryContainer, CookieShape()), contentAlignment = Alignment.Center) {
            Image(painterResource(if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) R.drawable.mark_dark else R.drawable.mark), null, Modifier.size(48.dp))
        }
        Column(Modifier.padding(start = 20.dp).weight(1f)) {
            Text(
                state.user ?: stringResource(if (state.teacher) R.string.start_teacher else R.string.start_guest),
                color = color,
                style = MaterialTheme.typography.headlineMediumEmphasized,
            )
            FlowRow(itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(state.deviceName, color = color, style = MaterialTheme.typography.titleMedium)
                if (state.kiosk) KioskMark(state.kioskUntil)
                BlockMarks(state.blocks, color)
            }
            if (stacked) clock()
        }
        if (!stacked) Column(horizontalAlignment = Alignment.End) { clock() }
    }
}

@Composable
private fun KioskMark(until: String?) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer, shape = CircleShape) {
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
private fun LockMissing(onSet: () -> Unit, modifier: Modifier) {
    Surface(
        modifier.fillMaxWidth().padding(horizontal = 24.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Row(Modifier.padding(start = 24.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.start_lock_required), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Button(onSet, ButtonDefaults.shapes()) { Text(stringResource(R.string.start_lock_set)) }
        }
    }
}

/** The most important thing on a teacher tablet. */
@Composable
private fun ClassroomButton(onClick: () -> Unit, modifier: Modifier) {
    Button(
        onClick,
        ButtonDefaults.shapesFor(ButtonDefaults.MediumContainerHeight),
        modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp).heightIn(min = 72.dp),
        contentPadding = PaddingValues(horizontal = 32.dp, vertical = 12.dp),
    ) {
        Icon(painterResource(R.drawable.ic_apps), null, Modifier.size(32.dp))
        Text(stringResource(R.string.classroom), Modifier.padding(start = 16.dp), style = MaterialTheme.typography.titleLargeEmphasized)
    }
}

/** The apps on a sheet of their own, so that every name is readable on every picture. */
@Composable
private fun Tiles(state: StartState, actions: StartActions) {
    Surface(
        Modifier.widthIn(max = 1080.dp).padding(vertical = 16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(36.dp),
    ) {
        if (state.apps.isEmpty() && state.bookmarks.isEmpty()) {
            Text(
                stringResource(R.string.start_no_apps),
                Modifier.widthIn(max = 480.dp).padding(32.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            return@Surface
        }
        LazyVerticalGrid(
            GridCells.Adaptive(128.dp),
            Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(state.apps, key = { "app " + it.id }) { Tile(it, state.themedIcons) { actions.openApp(it.id) } }
            if (state.bookmarks.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        stringResource(R.string.start_bookmarks),
                        Modifier.padding(start = 12.dp, top = 8.dp).semantics { heading() },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.titleMediumEmphasized,
                    )
                }
                items(state.bookmarks) { Tile(it, false) { actions.openPage(it.id) } }
            }
        }
    }
}

@Composable
private fun Tile(tile: StartTile, themed: Boolean, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    // The icon gives way under the finger and springs back.
    val size by animateFloatAsState(if (pressed) 0.88f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "tile")
    Column(
        Modifier.clip(RoundedCornerShape(24.dp)).clickable(touch, ripple(), role = Role.Button, onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val icon = Modifier.size(64.dp).graphicsLayer {
            scaleX = size
            scaleY = size
        }
        if (tile.icon != null) {
            AppIconView(tile, themed, icon)
        } else {
            Box(icon.background(MaterialTheme.colorScheme.secondaryContainer, IconShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_web), null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        Text(
            tile.label,
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** Material's floating toolbar, which must also hold large text and narrow screens, so it can break into rows. */
@Composable
private fun Bar(state: StartState, actions: StartActions, modifier: Modifier, reset: () -> Unit) {
    Surface(
        modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(36.dp),
        shadowElevation = 3.dp,
    ) {
        FlowRow(
            Modifier.padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.files) {
                Button(actions.files, ButtonDefaults.shapes(), Modifier.heightIn(min = 56.dp), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp)) {
                    Icon(painterResource(R.drawable.ic_folder), null, Modifier.size(24.dp))
                    Text(stringResource(if (state.user == null) R.string.files_sign_in else R.string.files_title), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium)
                }
            }
            if (state.appearance) BarButton(painterResource(R.drawable.ic_palette), stringResource(R.string.look_title), actions.appearance)
            if (state.desktop) BarButton(painterResource(R.drawable.ic_desktop), stringResource(R.string.desktop_open)) { actions.desktop(true) }
            More(reset, actions.admin)
        }
    }
}

/** What is seldom needed. */
@Composable
private fun More(reset: () -> Unit, admin: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        BarButton(rememberVectorPainter(Icons.Filled.MoreVert), stringResource(R.string.start_more)) { open = true }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.large) {
            MoreItem(Icons.Filled.Refresh, R.string.start_reset) { open = false; reset() }
            MoreItem(Icons.Filled.Settings, R.string.admin_title) { open = false; admin() }
        }
    }
}

@Composable
private fun MoreItem(icon: ImageVector, text: Int, onClick: () -> Unit) = DropdownMenuItem(
    text = { Text(stringResource(text), style = MaterialTheme.typography.bodyLarge) },
    onClick = onClick,
    leadingIcon = { Icon(icon, null) },
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
)

@Composable
private fun BarButton(icon: Painter, text: String, onClick: () -> Unit) {
    TextButton(
        onClick,
        ButtonDefaults.shapes(),
        Modifier.heightIn(min = 56.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Icon(icon, null, Modifier.size(24.dp))
        Text(text, Modifier.padding(start = 8.dp))
    }
}

@Composable
fun ResetDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Refresh, null) },
        title = { Text(stringResource(R.string.reset_ask_title)) },
        text = { Text(stringResource(R.string.reset_ask_text)) },
        confirmButton = { Button(onConfirm) { Text(stringResource(R.string.start_reset)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
