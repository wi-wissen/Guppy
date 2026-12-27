package io.github.wi_wissen.goldfish.ui

import android.content.res.Configuration
import android.graphics.BlurMaskFilter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.controls.ControlsState
import io.github.wi_wissen.goldfish.look.Backdrop
import io.github.wi_wissen.goldfish.look.Ink
import java.text.Collator
import kotlin.math.abs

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
    /** The first installed browser of the school, for the dock. */
    val browser: String? = null,
    val controls: ControlsState = ControlsState(),
    /** Android's quick settings are closed, so Guppy's own come from the top. */
    val ownQuickSettings: Boolean = false,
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
    val settings: () -> Unit = {},
    val openSettings: (SettingsSection) -> Unit = {},
    val controls: ControlsActions = ControlsActions(),
    val dark: (Boolean) -> Unit = {},
    /** Asks first. */
    val signOut: () -> Unit = {},
    val androidShade: () -> Unit = {},
)

/**
 * The home screen as Android's launcher has it on a tablet: the date with who and where at the top left, icons in a
 * grid directly on the picture, favourites in a dock, all apps with a search after swiping up. The measures are those of
 * the grid "6_by_5" for tablets in Launcher3, res/xml/device_profiles.xml. The time is in Android's status bar.
 */
@Composable
fun StartScreen(state: StartState, actions: StartActions, homePressed: Int = 0, topTouched: Int = 0, allAppsOpen: Boolean = false, quickOpen: Boolean = false) {
    var asking by rememberSaveable { mutableStateOf(false) }
    var allApps by rememberSaveable { mutableStateOf(allAppsOpen) }
    var quick by rememberSaveable { mutableStateOf(quickOpen) }
    LaunchedEffect(homePressed) {
        if (homePressed == 0) return@LaunchedEffect
        allApps = false
        quick = false
    }
    LaunchedEffect(topTouched) { if (topTouched > 0 && !allApps) quick = !quick }
    val up = {
        when {
            quick -> quick = false
            !state.kiosk -> allApps = true
        }
    }
    val down = {
        when {
            state.kiosk -> Unit
            state.ownQuickSettings -> quick = true
            else -> actions.androidShade()
        }
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).verticalSwipes(up, down)) {
        if (state.backdrop != null) Image(state.backdrop.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Home(state, actions, up) { asking = true }
        QuickPanel(quick, state, actions) { quick = false }
    }
    if (allApps && !state.kiosk) AllApps(state, actions) { allApps = false }
    if (asking) {
        ResetDialog(onDismiss = { asking = false }) {
            asking = false
            actions.reset()
        }
    }
}

/** Once for each swipe, as soon as the finger has gone far enough. The pages keep the sideways ones. */
private fun Modifier.verticalSwipes(up: () -> Unit, down: () -> Unit) = composed {
    val onUp by rememberUpdatedState(up)
    val onDown by rememberUpdatedState(down)
    pointerInput(Unit) {
        var way = 0f
        var done = false
        detectVerticalDragGestures(onDragStart = { way = 0f; done = false }) { _, step ->
            way += step
            if (!done && abs(way) > SWIPE.toPx()) {
                done = true
                if (way < 0) onUp() else onDown()
            }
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

/** What is where. */
private class Arranged(val dock: List<Place>, val grid: List<Place>, val all: List<Place>)

@Composable
private fun arrange(state: StartState, actions: StartActions, columns: Int): Arranged {
    val files = Place(stringResource(R.string.files_title), R.drawable.ic_folder, actions.files).takeIf { state.files }
    val classroom = Place(stringResource(R.string.classroom), R.drawable.ic_tablet, actions.classroom).takeIf { state.classroom }
    val settings = Place(stringResource(R.string.settings_title), R.drawable.ic_settings, actions.settings).takeIf { state.settings }
    val apps = state.apps.map { app -> Place(app, R.drawable.ic_apps) { actions.openApp(app.id) } }
    val pages = state.bookmarks.map { page -> Place(page, R.drawable.ic_web) { actions.openPage(page.id) } }
    val collator = Collator.getInstance()
    val byName = Comparator<Place> { a, b -> collator.compare(a.tile.label, b.tile.label) }
    // The school's order, otherwise the browser and then the first ones. A kiosk has few apps, they keep their names.
    val own = apps.take(state.first.coerceAtMost(apps.size))
    val favourites = (own.ifEmpty { apps.filter { it.tile.id == state.browser } } + apps).distinct()
    val dock = if (state.kiosk) emptyList() else (listOfNotNull(classroom, files) + favourites.take(DOCK_APPS)).take(columns)
    val others = (listOfNotNull(classroom, files) + own + ((apps - own.toSet()) + pages).sortedWith(byName)) - dock.toSet()
    return Arranged(dock, others, (listOfNotNull(classroom, files, settings) + apps + pages).sortedWith(byName))
}

@Composable
private fun Home(state: StartState, actions: StartActions, showAll: () -> Unit, reset: () -> Unit) {
    val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        val margin = when {
            wide -> if (maxWidth >= 1000.dp) 120.dp else 48.dp
            else -> if (maxWidth >= 700.dp) 54.dp else 16.dp
        }
        // Larger text needs wider places, or long names break in the middle of a word.
        val columns = ((maxWidth - margin * 2) / (100.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.5f))).toInt().coerceIn(3, 6)
        val arranged = arrange(state, actions, columns)
        val settings = Place(stringResource(R.string.settings_title), R.drawable.ic_settings, actions.settings).takeIf { state.settings }
        Column(Modifier.fillMaxSize()) {
            Glance(state, actions, margin, reset)
            Column(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(insets).padding(horizontal = margin)) {
                Grid(arranged.grid, settings, state, actions, columns, if (wide) 16.dp else 40.dp, showAll, Modifier.weight(1f))
                if (arranged.dock.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(bottom = if (wide) 24.dp else 48.dp), Arrangement.Center) {
                        val beside = (columns - arranged.dock.size) / 2f / columns
                        if (beside > 0) Spacer(Modifier.weight(beside))
                        arranged.dock.forEach { place ->
                            Box(Modifier.weight(1f / columns), contentAlignment = Alignment.Center) { DockIcon(place, state.themedIcons) }
                        }
                        if (beside > 0) Spacer(Modifier.weight(beside))
                    }
                }
            }
        }
    }
}

/** At the place of Android's glance area. */
@Composable
private fun Glance(state: StartState, actions: StartActions, margin: Dp, reset: () -> Unit) {
    val color = inkColor(state)
    val veil = veil(state) { it.head }
    Row(
        Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to veil, 0.6f to veil, 1f to veil.copy(alpha = 0f)))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .padding(start = margin, end = margin, top = 20.dp, bottom = 24.dp),
    ) {
        val hint = stringResource(if (state.user == null) R.string.files_sign_in else R.string.files_title)
        Row(
            Modifier.clip(RoundedCornerShape(28.dp)).clickable(state.files, onClickLabel = hint, role = Role.Button, onClick = actions.files).padding(8.dp),
            Arrangement.spacedBy(16.dp),
            Alignment.CenterVertically,
        ) {
            Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.secondaryContainer, CookieShape()), contentAlignment = Alignment.Center) {
                Image(painterResource(if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) R.drawable.mark_dark else R.drawable.mark), null, Modifier.size(34.dp))
            }
            Column {
                Text(state.date, color = color, style = MaterialTheme.typography.headlineSmall)
                FlowRow(itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val who = state.user ?: stringResource(if (state.teacher) R.string.start_teacher else R.string.start_guest)
                    Text(stringResource(R.string.start_who_where, who, state.deviceName), color = color, style = MaterialTheme.typography.bodyLarge)
                    if (state.kiosk) KioskMark(state.kioskUntil, actions, reset)
                    BlockMarks(state.blocks, color)
                }
            }
        }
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
private fun Grid(places: List<Place>, settings: Place?, state: StartState, actions: StartActions, columns: Int, gap: Dp, showAll: () -> Unit, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val lines = with(LocalDensity.current) { MaterialTheme.typography.labelLarge.lineHeight.toDp() } * 2
        val rows = ((maxHeight - HANDLE - if (state.lockMissing) NOTICE else 0.dp) / (ICON + 8.dp + lines + gap)).toInt().coerceAtLeast(1)
        val pages = withSettings(places, settings, columns * rows)
        val pager = rememberPagerState { pages.size }
        // A few stand at the bottom, within reach. Full pages all begin at the same height.
        Column(Modifier.fillMaxSize(), Arrangement.Bottom, Alignment.CenterHorizontally) {
            if (state.apps.isEmpty() && state.bookmarks.isEmpty()) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.start_no_apps),
                        Modifier.widthIn(max = 480.dp).softVeil(veil(state, Ink::labels)),
                        color = inkColor(state),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (state.lockMissing) LockMissing(actions.setLock, Modifier.padding(bottom = 8.dp))
            HorizontalPager(pager, (if (pages.size > 1) Modifier.weight(1f) else Modifier).fillMaxWidth()) { at ->
                Column(if (pages.size > 1) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
                    pages[at].chunked(columns).forEach { row ->
                        Row(Modifier.fillMaxWidth().padding(bottom = gap)) {
                            row.forEach { Tile(it, state.themedIcons, inkColor(state), veil(state, Ink::labels), Modifier.weight(1f)) }
                            if (row.size < columns) Spacer(Modifier.weight((columns - row.size).toFloat()))
                        }
                    }
                }
            }
            Handle(pager, state, showAll)
        }
    }
}

/**
 * The dots of the pages, and below them an arrow to all apps for whoever cannot swipe or does not know that one can.
 * Android's launcher shows the same arrow when an aid for operation is on.
 */
@Composable
private fun Handle(pager: PagerState, state: StartState, showAll: () -> Unit) {
    val label = stringResource(R.string.start_all_apps)
    Column(
        Modifier.height(HANDLE).widthIn(min = 96.dp).clip(CircleShape)
            .then(if (state.kiosk) Modifier else Modifier.clickable(role = Role.Button, onClick = showAll).semantics { contentDescription = label }),
        Arrangement.Center,
        Alignment.CenterHorizontally,
    ) {
        Dots(pager, state, Modifier)
        if (!state.kiosk) Icon(Icons.Filled.KeyboardArrowUp, null, Modifier.softVeil(veil(state, Ink::labels)).size(24.dp), tint = inkColor(state))
    }
}

/** Everything by name, below a search which also finds the pages of the school and those of "Einstellungen". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllApps(state: StartState, actions: StartActions, close: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var search by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val keyboard = LocalConfiguration.current.keyboard == Configuration.KEYBOARD_QWERTY
    LaunchedEffect(Unit) { if (keyboard) focus.requestFocus() }
    fun opening(place: Place) = Place(place.tile, place.symbol) {
        close()
        place.open()
    }
    val all = arrange(state, actions, 6).all
    val pages = SettingsSection.entries.filter { it.isThere(state.files, state.desktop) }
        .map { section -> Place(stringResource(section.title), section.icon) { actions.openSettings(section) } }
    val wanted = search.trim()
    val found = if (wanted.isEmpty()) all else (all + pages.filter { state.settings }).filter { it.tile.label.contains(wanted, ignoreCase = true) }
    ModalBottomSheet(close, sheetState = sheet, sheetMaxWidth = 1104.dp, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            TextField(
                search,
                { search = it },
                Modifier.padding(horizontal = 24.dp).widthIn(max = 480.dp).fillMaxWidth().focusRequester(focus),
                placeholder = { Text(stringResource(R.string.desktop_search)) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                singleLine = true,
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (wanted.isNotEmpty()) found.firstOrNull()?.let { opening(it).open() } }),
            )
            if (found.isEmpty()) Text(stringResource(R.string.start_nothing_found), Modifier.padding(32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            val width = 126.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
            LazyVerticalGrid(
                GridCells.Adaptive(width),
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(found) { Tile(opening(it), state.themedIcons, MaterialTheme.colorScheme.onSurface, Color.Transparent, Modifier) }
            }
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

private val ICON = 60.dp
private val HANDLE = 48.dp
private val SWIPE = 48.dp
private val NOTICE = 88.dp

/** Beside "Klassenraum" and "Meine Dateien". */
private const val DOCK_APPS = 3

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
private fun Tile(place: Place, themed: Boolean, ink: Color, veil: Color, modifier: Modifier) {
    val touch = remember { MutableInteractionSource() }
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).clickable(touch, null, role = Role.Button, onClick = place.open).padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Above the veil of its name.
        PlaceIcon(place, themed, touch, Modifier.zIndex(1f))
        Text(
            place.tile.label,
            Modifier.padding(top = 8.dp).softVeil(veil),
            color = ink,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** Without its name, as in every dock. TalkBack reads it. */
@Composable
private fun DockIcon(place: Place, themed: Boolean) {
    val touch = remember { MutableInteractionSource() }
    PlaceIcon(place, themed, touch, Modifier.clickable(touch, null, role = Role.Button, onClick = place.open).semantics { contentDescription = place.tile.label })
}

@Composable
private fun PlaceIcon(place: Place, themed: Boolean, touch: MutableInteractionSource, modifier: Modifier) {
    val pressed by touch.collectIsPressedAsState()
    val focused by touch.collectIsFocusedAsState()
    // The icon gives way under the finger and springs back.
    val size by animateFloatAsState(if (pressed) 0.88f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "tile")
    val ring = if (focused) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, IconShape) else Modifier
    val icon = modifier.size(ICON).graphicsLayer {
        scaleX = size
        scaleY = size
    }.then(ring)
    if (place.tile.icon != null) {
        AppIconView(place.tile, themed, icon)
    } else {
        Box(icon.background(MaterialTheme.colorScheme.primary, IconShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(place.symbol), null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.onPrimary)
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
