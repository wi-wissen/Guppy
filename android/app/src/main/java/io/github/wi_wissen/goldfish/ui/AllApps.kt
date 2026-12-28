package io.github.wi_wissen.goldfish.ui

import android.content.res.Configuration
import android.icu.text.AlphabeticIndex
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Everything by name on a sheet that comes up with the finger, below a search which also finds the pages of the school
 * and those of "Einstellungen". [height]: of the screen in pixels, which the finger has to go for the whole way.
 */
@Composable
internal fun AllApps(drawer: Drawer, state: StartState, all: List<Place>, actions: StartActions, height: Float) {
    // Made in a quiet moment, or the first swipe would wait for it.
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(QUIET_MS)
        ready = true
    }
    if (!drawer.isThere && !ready) return
    val back = remember { Animatable(0f) }
    PredictiveBackHandler(drawer.isOpen) { events ->
        try {
            events.collect { back.snapTo(it.progress) }
            drawer.close()
        } catch (e: CancellationException) {
            back.snapTo(0f)
            throw e
        }
    }
    LaunchedEffect(drawer.isOpen) { if (drawer.isOpen) back.snapTo(0f) }
    val title = stringResource(R.string.start_all_apps)
    val scrim = MaterialTheme.colorScheme.scrim
    val hidden = if (drawer.isThere) Modifier else Modifier.clearAndSetSemantics { }.layout { measurable, constraints ->
        measurable.measure(constraints)
        layout(constraints.maxWidth, constraints.maxHeight) { }
    }
    Box(Modifier.fillMaxSize().then(hidden)) {
        Box(Modifier.fillMaxSize().drawBehind { drawRect(scrim, alpha = SCRIM * drawer.part) }.pointerInput(Unit) { detectTapGestures { drawer.close() } })
        Surface(
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.statusBars).padding(top = LocalBarHeight.current + 16.dp).widthIn(max = 936.dp).fillMaxSize()
                .graphicsLayer {
                    translationY = (1 - drawer.part) * height
                    scaleX = 1 - SHRINK * back.value
                    scaleY = scaleX
                }
                .nestedScroll(remember(drawer, height) { Follow(drawer, height) })
                .draggable(rememberDraggableState { drawer.move(-it / height) }, Orientation.Vertical, onDragStopped = { drawer.release(-it / height) })
                .semantics {
                    paneTitle = title
                    dismiss { drawer.close(); true }
                },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) { Found(drawer.isOpen, drawer.isThere, state, all, actions) }
    }
}

/** At the top of the list the finger moves the sheet instead. */
private class Follow(private val drawer: Drawer, private val height: Float) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || drawer.part >= 1f) return Offset.Zero
        drawer.move(-available.y / height)
        return available
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
        drawer.move(-available.y / height)
        return available
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (drawer.part >= 1f) return Velocity.Zero
        drawer.release(-available.y / height)
        return available
    }
}

@Composable
private fun Found(open: Boolean, there: Boolean, state: StartState, all: List<Place>, actions: StartActions) {
    var search by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    // With a keyboard one types at once. The one on the screen would cover half of the apps, it comes with a touch.
    // Whoever arranges wants to drag.
    val keyboard = LocalConfiguration.current.keyboard == Configuration.KEYBOARD_QWERTY && LocalArranger.current == null
    val manager = LocalFocusManager.current
    var typing by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        when {
            open && keyboard -> focus.requestFocus()
            // The page stays there unseen. Its search must not keep the keyboard on the screen.
            !open && typing -> manager.clearFocus()
        }
    }
    val grid = rememberLazyGridState()
    LaunchedEffect(there) {
        if (there) return@LaunchedEffect
        search = ""
        grid.scrollToItem(0)
    }
    val pages = SettingsSection.entries.filter { it.isThere(state.files, state.ownAccount) }
        .map { section -> Place(stringResource(section.title), section.icon) { actions.openSettings(section) } }
    val wanted = search.trim()
    val found = if (wanted.isEmpty()) all else (all + pages.filter { state.settings }).filter { it.tile.label.contains(wanted, ignoreCase = true) }
    Column(Modifier.fillMaxSize().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.padding(vertical = 16.dp).size(32.dp, 4.dp).background(MaterialTheme.colorScheme.outline, CircleShape))
        TextField(
            search,
            { search = it },
            Modifier.padding(horizontal = 24.dp).widthIn(max = 480.dp).fillMaxWidth().focusRequester(focus).onFocusChanged { typing = it.isFocused },
            placeholder = { Text(stringResource(R.string.start_search)) },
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
            keyboardActions = KeyboardActions(onGo = { if (wanted.isNotEmpty()) found.firstOrNull()?.open() }),
        )
        Spacer(Modifier.height(8.dp))
        if (found.isEmpty()) Text(stringResource(R.string.start_nothing_found), Modifier.padding(32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        val long by remember { derivedStateOf { grid.canScrollForward || grid.canScrollBackward } }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale
            val phone = isPhone()
            val side = if (phone) 16.dp else SIDE
            val cell = when {
                phone -> 78.dp * scale.coerceIn(1f, 1.9f)
                scale > 1f -> 126.dp * scale.coerceAtMost(1.4f)
                else -> 96.dp
            }
            LazyVerticalGrid(
                GridCells.Fixed(((maxWidth - side * 2) / cell).toInt().coerceIn(2, 6)),
                Modifier.fillMaxSize(),
                grid,
                PaddingValues(side, 16.dp, side, 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(found) { Tile(it, state.themedIcons, MaterialTheme.colorScheme.onSurface, Color.Transparent, Modifier, actions) }
            }
            if (long && wanted.isEmpty()) Letters(found.map { it.tile.label }, Modifier.align(Alignment.CenterEnd)) { grid.scrollToItem(it) }
        }
    }
}

/** The letters some name begins with, and the place of the first one. "Ä" belongs to "A" in German. */
internal fun letters(names: List<String>, locale: Locale = Locale.getDefault()): List<Pair<String, Int>> {
    val index = AlphabeticIndex<Unit>(locale).buildImmutableIndex()
    return names.mapIndexed { at, name -> (index.getBucket(index.getBucketIndex(name)).label.takeIf { it.any(Char::isLetter) } ?: "#") to at }.distinctBy { it.first }
}

/** For the finger only: TalkBack scrolls the list, a keyboard searches. */
@Composable
private fun Letters(names: List<String>, modifier: Modifier, show: suspend (Int) -> Unit) {
    val letters = remember(names) { letters(names) }
    val current by rememberUpdatedState(letters)
    val goTo by rememberUpdatedState(show)
    var at by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    BoxWithConstraints(modifier.fillMaxHeight().padding(vertical = 24.dp).clearAndSetSemantics { }, contentAlignment = Alignment.CenterEnd) {
        val whole = maxHeight
        val line = (maxHeight / letters.size).coerceAtMost(28.dp)
        val pointed = at?.let(letters::getOrNull)
        if (pointed != null) {
            val top = ((whole - line * letters.size) / 2 + line * at!! + line / 2 - 36.dp).coerceIn(0.dp, (whole - 72.dp).coerceAtLeast(0.dp))
            Box(Modifier.align(Alignment.TopEnd).padding(top = top, end = 56.dp).size(72.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                Text(pointed.first, color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.headlineLarge)
            }
        }
        Column(
            Modifier.width(if (isPhone()) 28.dp else 40.dp).pointerInput(Unit) {
                awaitEachGesture {
                    var finger = awaitFirstDown()
                    while (finger.pressed) {
                        finger.consume()
                        val next = (finger.position.y / size.height * current.size).toInt().coerceIn(current.indices)
                        if (next != at) {
                            at = next
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            scope.launch { goTo(current[next].second) }
                        }
                        finger = awaitPointerEvent().changes.firstOrNull { it.id == finger.id } ?: break
                    }
                    at = null
                }
            },
        ) {
            val text = with(LocalDensity.current) { (line * 0.72f).coerceAtMost(14.dp).toSp() }
            letters.forEachIndexed { which, (letter, _) ->
                Box(Modifier.heightIn(max = line).fillMaxWidth().height(line), contentAlignment = Alignment.Center) {
                    val color = if (which == at) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    Text(letter, color = color, fontSize = text, lineHeight = text, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

private val SIDE = 40.dp
private const val SCRIM = 0.32f
private const val QUIET_MS = 1_000L

/** ScrollableLayoutManager.PREDICTIVE_BACK_MIN_SCALE is 0.9. */
private const val SHRINK = 0.1f
