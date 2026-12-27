package io.github.wi_wissen.goldfish.ui

import android.graphics.BlurMaskFilter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.look.Backdrop
import io.github.wi_wissen.goldfish.look.Ink
import java.text.Collator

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
    /** So many of the apps, from the first on, stand in the school's own order. The others are sorted with the bookmarks. */
    val first: Int = Int.MAX_VALUE,
    /** False in the kiosk. */
    val settings: Boolean = false,
    val themedIcons: Boolean = false,
)

/** First the school's apps in its order, then apps and websites together by name. True: a website, which looks no different. */
fun StartState.inOrder(): List<Pair<StartTile, Boolean>> {
    val collator = Collator.getInstance()
    val others = apps.drop(first).map { it to false } + bookmarks.map { it to true }
    return apps.take(first).map { it to false } + others.sortedWith { a, b -> collator.compare(a.first.label, b.first.label) }
}

class StartActions(
    val openApp: (String) -> Unit = {},
    val openPage: (String) -> Unit = {},
    val reset: () -> Unit = {},
    val admin: () -> Unit = {},
    val setLock: () -> Unit = {},
    val classroom: () -> Unit = {},
    val files: () -> Unit = {},
    val desktop: (Boolean) -> Unit = {},
    val settings: () -> Unit = {},
)

/**
 * The home screen as Android's launchers have it: icons with their names directly on the picture, in pages. Everything
 * else is in "Einstellungen", an icon like the others.
 */
@Composable
fun StartScreen(state: StartState, actions: StartActions) {
    var asking by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        if (state.backdrop != null) Image(state.backdrop.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Column(Modifier.fillMaxSize()) {
            Head(state, actions) { asking = true }
            Places(state, actions, Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)))
        }
    }
    if (asking) {
        ResetDialog(onDismiss = { asking = false }) {
            asking = false
            actions.reset()
        }
    }
}

@Composable
private fun inkColor(state: StartState): Color {
    val ink = state.backdrop?.ink ?: return MaterialTheme.colorScheme.onSurface
    return if (ink.black) Color.Black else Color.White
}

private fun veil(state: StartState, strength: (Ink) -> Float): Color {
    val ink = state.backdrop?.ink ?: return Color.Transparent
    return (if (ink.black) Color.White else Color.Black).copy(alpha = strength(ink))
}

/** Name and clock on the picture itself. A veil makes them readable where the picture alone does not. */
@Composable
private fun Head(state: StartState, actions: StartActions, reset: () -> Unit) {
    val color = inkColor(state)
    // Large text on a narrow screen: the clock goes below the name.
    val stacked = LocalDensity.current.fontScale > 1.3f && LocalWindowInfo.current.containerDpSize.width < 840.dp
    // It then reaches down to where the picture has its subject, which steps back.
    val veil = veil(state) { if (stacked) maxOf(it.head, 0.6f) else it.head }
    val clock: @Composable () -> Unit = {
        Text(state.time, color = color, style = MaterialTheme.typography.displayMediumEmphasized)
        Text(state.date, color = color, style = MaterialTheme.typography.titleMedium)
    }
    Row(
        Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to veil, 0.6f to veil, 1f to veil.copy(alpha = 0f)))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .padding(start = 24.dp, end = 32.dp, top = 16.dp, bottom = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val hint = stringResource(if (state.user == null) R.string.files_sign_in else R.string.files_title)
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(28.dp))
                .clickable(state.files, onClickLabel = hint, role = Role.Button, onClick = actions.files).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(72.dp).background(MaterialTheme.colorScheme.secondaryContainer, CookieShape()), contentAlignment = Alignment.Center) {
                Image(painterResource(if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) R.drawable.mark_dark else R.drawable.mark), null, Modifier.size(48.dp))
            }
            Column(Modifier.padding(start = 20.dp)) {
                Text(
                    state.user ?: stringResource(if (state.teacher) R.string.start_teacher else R.string.start_guest),
                    color = color,
                    style = MaterialTheme.typography.headlineMediumEmphasized,
                )
                FlowRow(itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(state.deviceName, color = color, style = MaterialTheme.typography.titleMedium)
                    if (state.kiosk) KioskMark(state.kioskUntil, actions, reset)
                    BlockMarks(state.blocks, color)
                }
                if (stacked) clock()
            }
        }
        if (!stacked) Column(horizontalAlignment = Alignment.End) { clock() }
    }
}

/** In the kiosk there are no settings. What an admin needs is behind this mark. */
@Composable
private fun KioskMark(until: String?, actions: StartActions, reset: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Surface(
            { open = true },
            color = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            shape = CircleShape,
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Lock, null, Modifier.size(16.dp))
                Text(
                    if (until == null) stringResource(R.string.start_kiosk) else stringResource(R.string.start_kiosk_until, until),
                    Modifier.padding(start = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.large) {
            @Composable
            fun entry(icon: Int, text: Int, onClick: () -> Unit) = DropdownMenuItem(
                text = { Text(stringResource(text), style = MaterialTheme.typography.bodyLarge) },
                onClick = { open = false; onClick() },
                leadingIcon = { Icon(painterResource(icon), null, Modifier.size(24.dp)) },
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            )
            entry(R.drawable.ic_reset, R.string.start_reset, reset)
            entry(R.drawable.ic_admin, R.string.admin_title, actions.admin)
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

/** One icon: an app, a page of the school, or "Meine Dateien". */
private class Place(val tile: StartTile, val symbol: Int, val open: () -> Unit) {
    constructor(label: String, symbol: Int, open: () -> Unit) : this(StartTile("", label, null), symbol, open)
}

@Composable
private fun Places(state: StartState, actions: StartActions, modifier: Modifier) {
    val files = stringResource(R.string.files_title)
    val classroom = stringResource(R.string.classroom)
    val places = buildList {
        if (state.classroom) add(Place(classroom, R.drawable.ic_tablet, actions.classroom))
        if (state.files) add(Place(files, R.drawable.ic_folder, actions.files))
        state.inOrder().forEach { (tile, website) ->
            add(Place(tile, if (website) R.drawable.ic_web else R.drawable.ic_apps) { if (website) actions.openPage(tile.id) else actions.openApp(tile.id) })
        }
    }
    val settings = Place(stringResource(R.string.settings_title), R.drawable.ic_settings, actions.settings).takeIf { state.settings }
    val all = places.size + if (settings == null) 0 else 1
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val lines = with(LocalDensity.current) { MaterialTheme.typography.labelLarge.lineHeight.toDp() } * 2
            // Wider with large text, so that a long name is not broken in the middle of a word.
            val most = (maxWidth / (136.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.4f))).toInt().coerceIn(2, 8)
            // Rows of the same length: nine icons stand as 5 and 4, not as 8 and a lonely one.
            val needed = (all + most - 1) / most
            val columns = if (needed < 2) most else (all + needed - 1) / needed
            val rows = ((maxHeight - DOTS - if (state.lockMissing) NOTICE else 0.dp) / (ICON + lines + 32.dp)).toInt().coerceAtLeast(1)
            val pages = withSettings(places, settings, columns * rows)
            val pager = rememberPagerState { pages.size }
            // A few stand at the bottom, within reach and clear of the picture. Full pages all begin at the same height.
            Column(Modifier.fillMaxSize(), Arrangement.Bottom) {
                if (state.lockMissing) LockMissing(actions.setLock, Modifier.padding(bottom = 8.dp))
                HorizontalPager(pager, (if (pages.size > 1) Modifier.weight(1f) else Modifier).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp)) { at ->
                    Column(if (pages.size > 1) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
                        pages[at].chunked(columns).forEach { row ->
                            Row(Modifier.fillMaxWidth()) {
                                row.forEach { Tile(it, state, Modifier.weight(1f)) }
                                if (row.size < columns) Spacer(Modifier.weight((columns - row.size).toFloat()))
                            }
                        }
                    }
                }
                Dots(pager, state, Modifier.align(Alignment.CenterHorizontally).height(DOTS))
            }
        }
        if (state.apps.isEmpty() && state.bookmarks.isEmpty()) {
            Text(
                stringResource(R.string.start_no_apps),
                Modifier.padding(24.dp).widthIn(max = 480.dp).softVeil(veil(state, Ink::labels)),
                color = inkColor(state),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** "Einstellungen" is the last icon of the first page, so that nobody has to look for it. */
private fun withSettings(places: List<Place>, settings: Place?, perPage: Int): List<List<Place>> {
    if (settings == null) return places.chunked(perPage)
    if (places.size < perPage) return listOf(places + settings)
    if (perPage == 1) return listOf(listOf(settings)) + places.chunked(1)
    return listOf(places.take(perPage - 1) + settings) + places.drop(perPage - 1).chunked(perPage)
}

private val ICON = 68.dp
private val DOTS = 40.dp
private val NOTICE = 88.dp

@Composable
private fun Dots(pager: PagerState, state: StartState, modifier: Modifier) = Row(
    modifier.clearAndSetSemantics { },
    Arrangement.spacedBy(8.dp),
    Alignment.CenterVertically,
) {
    if (pager.pageCount < 2) return@Row
    repeat(pager.pageCount) {
        val here = pager.currentPage == it
        val width by animateDpAsState(if (here) 24.dp else 8.dp, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "dot")
        Box(Modifier.softVeil(veil(state, Ink::labels)).size(width.coerceAtLeast(8.dp), 8.dp).background(inkColor(state).copy(alpha = if (here) 1f else 0.6f), CircleShape))
    }
}

/** A veil behind a text without an edge, so that it does not look like a box. Full strength under the text itself. */
private fun Modifier.softVeil(color: Color): Modifier = if (color.alpha == 0f) this else drawBehind {
    val blur = 8.dp.toPx()
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toArgb()
        maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
    }
    drawContext.canvas.nativeCanvas.drawRoundRect(-blur, -blur, size.width + blur, size.height + blur, blur * 2, blur * 2, paint)
}

@Composable
private fun Tile(place: Place, state: StartState, modifier: Modifier) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    // The icon gives way under the finger and springs back.
    val size by animateFloatAsState(if (pressed) 0.88f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "tile")
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).clickable(touch, null, role = Role.Button, onClick = place.open).padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Above the veil of its name.
        val icon = Modifier.zIndex(1f).size(ICON).graphicsLayer {
            scaleX = size
            scaleY = size
        }
        if (place.tile.icon != null) {
            AppIconView(place.tile, state.themedIcons, icon)
        } else {
            Box(icon.background(MaterialTheme.colorScheme.primaryContainer, IconShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(place.symbol), null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        // Room for two lines, but the veil only as large as the name.
        Box(Modifier.padding(top = 8.dp).heightIn(min = with(LocalDensity.current) { MaterialTheme.typography.labelLarge.lineHeight.toDp() } * 2)) {
            Text(
                place.tile.label,
                Modifier.softVeil(veil(state, Ink::labels)),
                color = inkColor(state),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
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
