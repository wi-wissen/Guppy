package io.github.wi_wissen.goldfish.ui

import android.graphics.BlurMaskFilter
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.apps.Shortcut
import io.github.wi_wissen.goldfish.capture.Side
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.config.HomeList
import io.github.wi_wissen.goldfish.config.WebAddress
import io.github.wi_wissen.goldfish.controls.ControlsState
import io.github.wi_wissen.goldfish.files.Unsaved
import io.github.wi_wissen.goldfish.look.AppIcon
import io.github.wi_wissen.goldfish.look.Backdrop
import io.github.wi_wissen.goldfish.look.Ink
import java.text.Collator
import kotlin.math.abs

/** With an [icon] in the common shape, see AppIcons, and its drawing in one colour, or with a [symbol] of Guppy, or a folder. */
class StartTile private constructor(
    val id: String,
    val label: String,
    val icon: ImageBitmap?,
    val mark: ImageBitmap?,
    val symbol: Int?,
    val shortcuts: List<Shortcut> = emptyList(),
    /** Of a folder. */
    val inside: List<StartTile> = emptyList(),
) {
    constructor(id: String, label: String, icon: AppIcon, shortcuts: List<Shortcut> = emptyList()) : this(id, label, icon.icon.asImageBitmap(), icon.mark?.asImageBitmap(), null, shortcuts)
    constructor(label: String, symbol: Int) : this("", label, null, null, symbol)
    constructor(label: String, inside: List<StartTile>) : this("", label, null, null, null, inside = inside)
}

/** First the school's apps in its order, then apps and pages together by name. True: a page, which looks no different. */
fun StartState.inOrder(): List<Pair<StartTile, Boolean>> {
    val collator = Collator.getInstance()
    val others = apps.drop(first).map { it to false } + bookmarks.map { it to true }
    return apps.take(first).map { it to false } + others.sortedWith { a, b -> collator.compare(a.first.label, b.first.label) }
}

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
    /** "Klassenraum" is among all apps only and leads to the sign-in for teachers. */
    val classroomSignIn: Boolean = false,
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
    /** See [AppearanceState.canBeDark]. */
    val canBeDark: Boolean = true,
    /** What the school has put where. Null: Guppy arranges it. */
    val home: HomeLayout? = null,
    /** False: there is nothing but the start screen. */
    val allApps: Boolean = true,
    /** The kiosk comes from a teacher in the classroom, for now. */
    val byTeacher: Boolean = false,
    /** The marks of the blocks stand beside Android's clock already. */
    val marksAbove: Boolean = false,
    val unsaved: Unsaved = Unsaved(),
    /** Files of the session before were lost. */
    val lost: Boolean = false,
    /** The person was signed out without wanting it. */
    val cutOff: Boolean = false,
) {
    val hasDrawer get() = allApps && !kiosk
}

class StartActions(
    val openApp: (String) -> Unit = {},
    val openPage: (String) -> Unit = {},
    val openShortcut: (Shortcut) -> Unit = {},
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
    /** The left half opens the notifications, the right one the quick settings. */
    val androidShade: (Boolean) -> Unit = {},
    /** Guppy's own instead. False: nobody can draw it now. */
    val panel: (Side) -> Boolean = { false },
    val saveAgain: () -> Unit = {},
    val lostSeen: () -> Unit = {},
)

/**
 * The home screen as Android's launcher has it on a tablet: the date with who and where at the top left, icons in a
 * grid directly on the picture, favourites in a dock, all apps with a search after swiping up. The measures are those of
 * the grid "6_by_5" for tablets in Launcher3, res/xml/device_profiles.xml. The time is in Android's status bar.
 */
@Composable
fun StartScreen(everything: StartState, actions: StartActions, homePressed: Int = 0, allAppsOpen: Boolean = false, quickOpen: Boolean = false, helped: Boolean = rememberHelped()) {
    val arranger = LocalArranger.current
    // Whoever arranges has all apps to choose from, also where the school shows none but its own.
    val state = if (arranger == null) everything else everything.copy(home = arranger.shown, allApps = true, kiosk = false, blocks = emptySet(), lockMissing = false, helpMissing = false, noticesMissing = false, unsaved = Unsaved(), lost = false)
    var asking by rememberSaveable { mutableStateOf(false) }
    val drawer = rememberDrawer(allAppsOpen)
    var quick by rememberSaveable { mutableStateOf(quickOpen) }
    var pressed by remember { mutableStateOf<IntOffset?>(null) }
    var folder by remember { mutableStateOf<Pair<Place, Rect>?>(null) }
    var folderCloses by remember { mutableStateOf(false) }
    val origin = LocalOrigin.current
    val touched = remember { arrayOf(Rect.Zero) }
    val openFolder = { place: Place ->
        folderCloses = false
        if (arranger == null) folder = place to touched[0] else arranger.openFolder = place.piece?.name
    }
    LaunchedEffect(homePressed) {
        if (homePressed == 0) return@LaunchedEffect
        drawer.close()
        quick = false
        folderCloses = true
        pressed = null
    }
    // An app has grown out of all apps. Nobody comes back to them, as in Launcher3.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        drawer.shut()
        folder = null
    }
    // As at the upper edge: on the left the notifications, on the right the quick settings.
    val down = { left: Boolean ->
        when {
            !state.ownQuickSettings -> if (!state.kiosk) actions.androidShade(left)
            actions.panel(if (left) Side.NOTICES else Side.CONTROLS) -> Unit
            !state.kiosk -> quick = true // without the service that draws the panel
        }
    }
    val haptic = LocalHapticFeedback.current
    CompositionLocalProvider(LocalHomePressed provides homePressed, LocalOrigin provides { touched[0] = it; origin(it) }) {
        BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).then(if (arranger == null) Modifier else Modifier.arranging(arranger, drawer))) {
            val height = constraints.maxHeight.toFloat()
            val middle = constraints.maxWidth / 2f
            val swipes = Modifier.verticalSwipes(drawer.takeIf { state.hasDrawer && !quick }, height, { quick = false }) { x -> down(x < middle) }
            val presses = if (!state.settings || arranger != null) Modifier else Modifier.pointerInput(Unit) {
                detectTapGestures(onLongPress = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    pressed = it.round()
                })
            }
            if (state.backdrop != null) Image(state.backdrop.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            val aside = if (!drawer.isThere && folder == null && !quick) Modifier else Modifier.clearAndSetSemantics { }.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup()
            Box(
                Modifier.fillMaxSize().then(swipes).then(presses).then(aside).graphicsLayer {
                    scaleX = 1 - AWAY * drawer.part
                    scaleY = scaleX
                },
            ) { Home(state, actions, drawer::open, openFolder, helped) { asking = true } }
            if (state.hasDrawer) AllApps(drawer, state, arrange(state, actions, 6, openFolder).all, actions, height)
            if (arranger == null) folder?.let { (place, from) -> OpenFolder(place, from, folderCloses, state, actions, helped, { folderCloses = true }) { folder = null } }
            else ArrangedFolder(arranger, arrange(state, actions, 6, openFolder), state, actions, helped)
            QuickPanel(quick, state, actions) { quick = false }
            if (arranger != null) UnderFinger(arranger, state.themedIcons)
            pressed?.let { finger ->
                val look = PressEntry(stringResource(R.string.start_style), painterResource(R.drawable.ic_palette), tinted = true) { actions.openSettings(SettingsSection.LOOK) }
                PressMenu(listOf(look), remember(finger) { AtFinger(finger) }) { pressed = null }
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

/** Counts how often somebody has pressed home, which closes what is open. */
private val LocalHomePressed = staticCompositionLocalOf { 0 }

/**
 * Upwards the [drawer] follows the finger. Downwards, or without a drawer, the direction counts once the finger has gone
 * far enough. The pages keep the sideways ones.
 */
private fun Modifier.verticalSwipes(drawer: Drawer?, height: Float, up: () -> Unit, down: (Float) -> Unit) = composed {
    val onUp by rememberUpdatedState(up)
    val onDown by rememberUpdatedState(down)
    val moved by rememberUpdatedState(drawer)
    var way by remember { mutableFloatStateOf(0f) }
    var done by remember { mutableStateOf(false) }
    var from by remember { mutableFloatStateOf(0f) }
    val far = with(LocalDensity.current) { SWIPE.toPx() }
    val drag = rememberDraggableState { step ->
        way += step
        val now = moved
        if (now != null && (way < 0 || now.part > 0f)) {
            now.move(-step / height)
        } else if (!done && abs(way) > far) {
            done = true
            if (way < 0) onUp() else onDown(from)
        }
    }
    draggable(drag, Orientation.Vertical, onDragStarted = { way = 0f; done = false; from = it.x }, onDragStopped = { speed -> moved?.takeIf { it.part > 0f || way < 0 }?.release(-speed / height) })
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
internal class Arranged(
    val dock: List<Place>,
    /** Where the school breaks its pages. One list: where the screen ends. */
    val pages: List<List<Place>>,
    val all: List<Place>,
    /** So many of the first page belong to the dock, which is too narrow for them. */
    val overflow: Int = 0,
)

@Composable
internal fun arrange(state: StartState, actions: StartActions, columns: Int, openFolder: (Place) -> Unit): Arranged {
    val files = Place(stringResource(R.string.files_title), R.drawable.ic_folder, actions.files).takeIf { state.files }
    val room = Place(stringResource(R.string.classroom), R.drawable.ic_tablet, actions.classroom)
    val classroom = room.takeIf { state.classroom }
    val signIn = room.takeIf { state.classroomSignIn && !state.classroom }
    val settings = Place(stringResource(R.string.settings_title), R.drawable.ic_settings, actions.settings).takeIf { state.settings }
    val apps = state.apps.map { app -> Place(app, piece = Piece(app.id)) { actions.openApp(app.id) } }
    val pages = state.bookmarks.map { page -> Place(page, piece = Piece(page.id)) { actions.openPage(page.id) } }
    val collator = Collator.getInstance()
    val byName = Comparator<Place> { a, b -> collator.compare(a.tile.label, b.tile.label) }
    val all = (listOfNotNull(classroom, signIn, files, settings) + apps + pages).sortedWith(byName)
    state.home?.let { home ->
        val known = apps.associateBy { it.tile.id } + pages.associateBy { WebAddress.key(it.tile.id) }
        fun find(item: String) = known[WebAddress.key(item)]
        val dock = listOfNotNull(classroom, files) + home.dock.mapNotNull(::find)
        val rest = dock.drop(columns)
        val there = home.pages.map { page ->
            page.mapNotNull { entry ->
                when (entry) {
                    is HomeEntry.Item -> find(entry.item)
                    is HomeEntry.Folder -> entry.items.mapNotNull(::find).takeIf { it.isNotEmpty() }?.let { Place(entry.name, it, openFolder) }
                }
            }
        }
        return Arranged(dock.take(columns), if (there.isEmpty()) listOf(rest) else listOf(rest + there[0]) + there.drop(1), all, rest.size)
    }
    // The school's order, otherwise the browser and then the first ones. A kiosk has few apps, they keep their names.
    val own = apps.take(state.first.coerceAtMost(apps.size))
    val favourites = (own.ifEmpty { apps.filter { it.tile.id == state.browser } } + apps).distinct()
    val dock = if (state.kiosk) emptyList() else (listOfNotNull(classroom, files) + favourites.take(DOCK_APPS)).take(columns)
    // A single app stands alone. The way to one's files is the name at the top.
    val ownPages = listOfNotNull(classroom, files.takeUnless { state.kiosk && apps.size + pages.size == 1 })
    val others = (ownPages + own + ((apps - own.toSet()) + pages).sortedWith(byName)) - dock.toSet()
    return Arranged(dock, listOf(others), all)
}

@Composable
private fun Home(state: StartState, actions: StartActions, showAll: () -> Unit, openFolder: (Place) -> Unit, helped: Boolean, reset: () -> Unit) {
    val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        val margin = when {
            wide -> if (maxWidth >= 1000.dp) 120.dp else 48.dp
            else -> if (maxWidth >= 700.dp) 54.dp else 16.dp
        }
        // Larger text needs wider places, or long names break in the middle of a word.
        val scale = LocalDensity.current.fontScale
        val phone = isPhone()
        val cell = if (phone) 80.dp * scale.coerceIn(1f, 1.9f) else 100.dp * scale.coerceIn(1f, 1.5f)
        val columns = ((maxWidth - margin * 2) / cell).toInt().coerceIn(if (phone) 2 else 3, 6)
        val arranged = arrange(state, actions, columns, openFolder)
        val settings = Place(stringResource(R.string.settings_title), R.drawable.ic_settings, actions.settings).takeIf { state.settings }
        Column(Modifier.fillMaxSize()) {
            if (LocalArranger.current == null) Glance(state, actions, margin, reset) else ArrangeBar(margin) { Glance(state, StartActions(), margin) { } }
            Column(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(insets).padding(horizontal = margin)) {
                val sign = Modifier.widthIn(max = 640.dp).padding(bottom = 12.dp)
                if (state.lost) LostSign(actions.lostSeen, sign)
                if (state.cutOff) CutOffSign(actions.files, sign)
                UnsavedSign(state.unsaved, actions.saveAgain, sign)
                Grid(arranged, settings, state, actions, columns, if (wide) 16.dp else if (phone) 24.dp else 40.dp, showAll, helped, Modifier.weight(1f))
                if (arranged.dock.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().dockOf(LocalArranger.current).padding(bottom = if (wide) 24.dp else if (phone) 32.dp else 48.dp), Arrangement.Center) {
                        val beside = (columns - arranged.dock.size) / 2f / columns
                        if (beside > 0) Spacer(Modifier.weight(beside))
                        arranged.dock.forEach { place ->
                            Box(Modifier.weight(1f / columns), contentAlignment = Alignment.Center) {
                                Pressable(place, actions, list = HomeList.Dock) { open, press -> AppTile(place.tile, state.themedIcons, ICON_SIZE, open, onLongPress = press) }
                            }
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
                    if (state.kiosk) KioskMark(state.byTeacher, state.kioskUntil, actions, reset)
                    if (!state.marksAbove) BlockMarks(state.blocks, color)
                }
            }
        }
    }
}

/** In the kiosk there are no settings. What an admin needs is behind this mark. */
@Composable
private fun KioskMark(byTeacher: Boolean, until: String?, actions: StartActions, reset: () -> Unit) {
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
                    when {
                        byTeacher && until != null -> stringResource(R.string.start_limited_until, until)
                        byTeacher -> stringResource(R.string.start_limited)
                        until != null -> stringResource(R.string.start_kiosk_until, until)
                        else -> stringResource(R.string.start_kiosk)
                    },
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

/** What an admin has to put right on this device. */
@Composable
internal fun Notices(state: StartState, actions: StartActions, modifier: Modifier) {
    if (state.lockMissing) Notice(R.string.start_lock_required, R.string.start_lock_set, actions.setLock, modifier)
    if (state.helpMissing) Notice(R.string.start_help_missing, R.string.admin_title, actions.admin, modifier)
    if (state.noticesMissing) Notice(R.string.start_notices_missing, R.string.admin_title, actions.admin, modifier)
}

private val StartState.notices get() = listOf(lockMissing, helpMissing, noticesMissing).count { it }

@Composable
private fun Notice(@StringRes text: Int, @StringRes button: Int, onClick: () -> Unit, modifier: Modifier) {
    Surface(
        modifier.fillMaxWidth().padding(horizontal = 24.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Row(Modifier.padding(start = 24.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(text), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Button(onClick, ButtonDefaults.shapes()) { Text(stringResource(button)) }
        }
    }
}

/** One icon: an app, a page of the school, "Meine Dateien", or a folder with what is [inside]. */
internal class Place(val tile: StartTile, val inside: List<Place> = emptyList(), /** Null: it stands there by itself. */ val piece: Piece? = null, action: (Place) -> Unit) {
    constructor(label: String, symbol: Int, open: () -> Unit) : this(StartTile(label, symbol), action = { open() })
    constructor(label: String, inside: List<Place>, open: (Place) -> Unit) : this(StartTile(label, inside.map { it.tile }), inside, Piece(label, isFolder = true), open)

    val open: () -> Unit = { action(this) }
}

@Composable
private fun Grid(arranged: Arranged, settings: Place?, state: StartState, actions: StartActions, columns: Int, gap: Dp, showAll: () -> Unit, helped: Boolean, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val lines = with(LocalDensity.current) { MaterialTheme.typography.labelLarge.lineHeight.toDp() } * 2
        val rows = ((maxHeight - (if (helped) HANDLE else DOTS) - NOTICE * state.notices) / (ICON_SIZE + 8.dp + lines + gap)).toInt().coerceAtLeast(1)
        val arranger = LocalArranger.current
        val pages = screenPages(arranged.pages, settings, columns * rows, arranger)
        val pager = rememberPagerState { pages.size }
        if (arranger != null) ArrangedPages(arranger, pager, columns * rows - (if (settings == null) 0 else 1) - arranged.overflow, columns * rows)
        // The few apps of a kiosk stand in the middle.
        val few = state.kiosk && arranged.pages.sumOf { it.size } < columns
        val none = arranger == null && state.apps.isEmpty() && state.bookmarks.isEmpty()
        // All others stand at the bottom, within reach: on every page, and while somebody arranges them just as for pupils.
        val fills = !few && !none
        Column(Modifier.fillMaxSize(), if (few) Arrangement.Center else Arrangement.Bottom, Alignment.CenterHorizontally) {
            if (none) {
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
            Notices(state, actions, Modifier.padding(bottom = 8.dp))
            HorizontalPager(pager, (if (fills) Modifier.weight(1f) else Modifier).fillMaxWidth(), userScrollEnabled = arranger?.drag == null) { at ->
                val skip = if (at == 0) arranged.overflow else 0
                CellPage(pages[at], columns, gap, if (fills) Modifier.fillMaxSize() else Modifier.fillMaxWidth(), few, fromBottom = true, list = HomeList.Page(at), skip = skip) { place ->
                    Tile(place, state.themedIcons, inkColor(state), veil(state, Ink::labels), Modifier, actions, if (pages[at].indexOf(place) < skip) HomeList.Dock else HomeList.Page(at))
                }
            }
            if (helped && state.hasDrawer) Handle(pager, state, showAll) else Box(Modifier.height(DOTS), contentAlignment = Alignment.Center) { Dots(pager, inkColor(state), veil(state, Ink::labels)) }
        }
    }
}

/** The dots, and below them an arrow to all apps for whoever cannot swipe. Launcher3 has it for the same people. */
@Composable
private fun Handle(pager: PagerState, state: StartState, showAll: () -> Unit) {
    val label = stringResource(R.string.start_all_apps)
    Column(
        Modifier.height(HANDLE).widthIn(min = 96.dp).clip(CircleShape).clickable(role = Role.Button, onClick = showAll).semantics { contentDescription = label },
        Arrangement.Center,
        Alignment.CenterHorizontally,
    ) {
        Dots(pager, inkColor(state), veil(state, Ink::labels))
        Icon(Icons.Filled.KeyboardArrowUp, null, Modifier.softVeil(veil(state, Ink::labels)).size(24.dp), tint = inkColor(state))
    }
}

/** "Einstellungen" is the last icon of the first page, so that nobody has to look for it. */
private fun screenPages(pages: List<List<Place>>, settings: Place?, perPage: Int, arranger: Arranger?): List<List<Place>> {
    val shown = ArrayList<List<Place>>()
    for (page in pages) {
        if (page.isEmpty() && arranger == null) continue
        var rest = page
        if (shown.isEmpty() && settings != null) {
            if (perPage == 1) shown += listOf(settings) else {
                shown += rest.take(perPage - 1) + settings
                rest = rest.drop(perPage - 1)
                if (rest.isEmpty()) continue
            }
        }
        shown += if (rest.isEmpty()) listOf(rest) else rest.chunked(perPage)
    }
    if (shown.isEmpty()) shown += listOfNotNull(settings)
    // Beyond the last one waits a new page.
    if (arranger?.drag != null && shown.last().any { it.piece != null && it.piece.key != arranger.drag?.piece?.key }) shown += emptyList<Place>()
    return shown
}

private val HANDLE = 48.dp
private val DOTS = 24.dp
private val SWIPE = 48.dp
private val NOTICE = 88.dp

/** Launcher3's workspace_content_scale is 0.97. */
private const val AWAY = 0.03f

/** Beside "Klassenraum" and "Meine Dateien". */
internal const val DOCK_APPS = 3

@Composable
internal fun Dots(pager: PagerState, ink: Color, veil: Color) = Row(
    Modifier.clearAndSetSemantics { },
    Arrangement.spacedBy(6.dp),
    Alignment.CenterVertically,
) {
    if (pager.pageCount < 2) return@Row
    repeat(pager.pageCount) {
        val here = pager.currentPage == it
        val width by animateDpAsState(if (here) 18.dp else 6.dp, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "dot")
        Box(Modifier.softVeil(veil).size(width.coerceAtLeast(6.dp), 6.dp).background(ink.copy(alpha = if (here) 1f else 0.5f), CircleShape))
    }
}

/** A veil behind a text without an edge, so that it does not look like a box. Full strength under the text itself. */
internal fun Modifier.softVeil(color: Color): Modifier = if (color.alpha == 0f) this else drawBehind {
    val blur = 8.dp.toPx()
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toArgb()
        maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
    }
    drawContext.canvas.nativeCanvas.drawRoundRect(-blur, -blur, size.width + blur, size.height + blur, blur * 2, blur * 2, paint)
}

@Composable
internal fun Tile(place: Place, themed: Boolean, ink: Color, veil: Color, modifier: Modifier, actions: StartActions, list: HomeList? = null) = Pressable(place, actions, modifier, list) { open, press ->
    AppTile(place.tile, themed, ICON_SIZE, open, Modifier.fillMaxWidth(), PaddingValues(horizontal = if (isPhone()) 1.dp else 4.dp), press) {
        Text(
            place.tile.label,
            Modifier.padding(top = 8.dp).softVeil(veil),
            color = ink,
            style = if (isPhone()) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * A long press shows what the app itself offers. An icon without shortcuts has no long press. While somebody arranges, it
 * lifts the icon instead, see [lifts].
 */
@Composable
private fun Pressable(place: Place, actions: StartActions, modifier: Modifier = Modifier, list: HomeList? = null, icon: @Composable (open: () -> Unit, press: (() -> Unit)?) -> Unit) {
    val arranger = LocalArranger.current
    if (arranger != null) return Liftable(place, list, arranger, modifier) { icon(it, null) }
    val home = LocalHomePressed.current
    var open by remember(home) { mutableStateOf(false) }
    val shortcuts = place.tile.shortcuts
    Box(modifier) {
        icon(place.open, if (shortcuts.isEmpty()) null else ({ open = true }))
        if (open) {
            val entries = shortcuts.map { shortcut -> PressEntry(shortcut.label, shortcut.icon?.let { BitmapPainter(it.asImageBitmap()) }) { actions.openShortcut(shortcut) } }
            PressMenu(entries, AboveIcon) { open = false }
        }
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
