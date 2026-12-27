package io.github.wi_wissen.goldfish.ui

import android.graphics.Color.HSVToColor
import android.graphics.Color.colorToHSV
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.config.Accent
import io.github.wi_wissen.goldfish.config.AccountLook
import io.github.wi_wissen.goldfish.config.LookColor
import io.github.wi_wissen.goldfish.config.Style
import io.github.wi_wissen.goldfish.look.Backdrop
import io.github.wi_wissen.goldfish.look.Choice
import io.github.wi_wissen.goldfish.look.Look
import io.github.wi_wissen.goldfish.look.Picture
import io.github.wi_wissen.goldfish.look.Wallpapers
import io.github.wi_wissen.goldfish.look.rgb
import kotlin.math.roundToInt

class AppearanceState(
    val choice: Choice,
    val look: Look,
    /** Of the school, if it has chosen one. */
    val school: Picture? = null,
    /** How long the choice lasts. */
    @get:StringRes val lasts: Int = R.string.look_lasts_guest,
    val backdrop: Backdrop? = null,
    /** Null: this tablet does not let us set them. */
    val aids: Aids? = null,
)

/** Of the tablet, not of the person: both end with the reset. */
data class Aids(val fontScale: Float = 1f, val magnification: Boolean = false)

/** Light or dark, colour and wallpaper. Everything applies at once, so the page itself is the preview too. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceScreen(
    state: AppearanceState,
    onClose: () -> Unit,
    messages: SnackbarHostState = remember { SnackbarHostState() },
    thumbnail: suspend (Picture, Boolean) -> ImageBitmap? = { _, _ -> null },
    setAids: (Aids) -> Unit = {},
    change: ((Choice) -> Choice) -> Unit,
) {
    Scaffold(
        snackbarHost = { SnackbarHost(messages) },
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.look_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMediumEmphasized) },
                navigationIcon = {
                    val label = stringResource(R.string.close)
                    IconButton(onClose, Modifier.semantics { contentDescription = label }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                },
            )
        },
    ) { inner ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(inner)) {
            val options: @Composable () -> Unit = {
                Styles(state.choice.account.style) { style -> change { it.with(style) } }
                Colors(state, change)
                state.aids?.let { Reading(it, setAids) }
                Pictures(state, thumbnail) { id -> change { it.withWallpaper(id) } }
                Text(stringResource(state.lasts), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            if (maxWidth >= 840.dp) {
                Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                    Preview(state.backdrop, Modifier.weight(0.42f).padding(top = 8.dp))
                    Column(Modifier.weight(0.58f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 24.dp), Arrangement.spacedBy(20.dp)) { options() }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                    Arrangement.spacedBy(20.dp),
                    Alignment.CenterHorizontally,
                ) {
                    Preview(state.backdrop, Modifier.widthIn(max = 400.dp))
                    options()
                }
            }
        }
    }
}

/** A small tablet in the colours of now. */
@Composable
private fun Preview(backdrop: Backdrop?, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.look_preview)
    Box(
        modifier.fillMaxWidth().aspectRatio(1.6f).clip(RoundedCornerShape(28.dp)).background(colors.surfaceContainerHighest)
            .border(6.dp, colors.inverseSurface, RoundedCornerShape(28.dp)).clearAndSetSemantics { contentDescription = label },
    ) {
        if (backdrop != null) Image(backdrop.image, null, Modifier.fillMaxSize().padding(6.dp).clip(RoundedCornerShape(22.dp)), contentScale = ContentScale.Crop)
        Column(Modifier.fillMaxSize().padding(22.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
            val ink = if (backdrop?.ink?.black == true) Color.Black else Color.White
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Box(Modifier.size(26.dp).background(colors.secondaryContainer, CookieShape()))
                Box(Modifier.size(64.dp, 16.dp).background(ink.copy(alpha = 0.85f), CircleShape))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.background(colors.surfaceContainer, RoundedCornerShape(20.dp)).padding(14.dp),
                    Arrangement.spacedBy(12.dp),
                ) {
                    listOf(colors.primary, colors.secondary, colors.tertiary, colors.primaryContainer, colors.tertiaryContainer).forEach {
                        Box(Modifier.size(32.dp).background(it, RoundedCornerShape(11.dp)))
                    }
                }
                Row(Modifier.background(colors.surfaceContainerHigh, CircleShape).padding(5.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(58.dp, 20.dp).background(colors.primary, CircleShape))
                    repeat(3) { Box(Modifier.size(13.dp).background(colors.onSurfaceVariant, CircleShape)) }
                    Box(Modifier.width(2.dp))
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, chosen: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        FlowRow(Modifier.semantics(mergeDescendants = true) { heading() }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLargeEmphasized)
            if (chosen != null) {
                Text(chosen, Modifier.align(Alignment.Bottom), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
            }
        }
        content()
    }
}

@Composable
private fun Styles(chosen: Style?, choose: (Style?) -> Unit) = Section(stringResource(R.string.look_style)) {
    val options = listOf(
        Triple(null, R.string.look_auto, R.drawable.ic_auto),
        Triple(Style.LIGHT, R.string.look_light, R.drawable.ic_light),
        Triple(Style.DARK, R.string.look_dark, R.drawable.ic_dark),
    )
    // Large text needs the room of the icons.
    val narrow = LocalDensity.current.fontScale > 1.3f && LocalWindowInfo.current.containerDpSize.width < 1000.dp
    Row(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { at, (style, label, icon) ->
            ToggleButton(
                checked = chosen == style,
                onCheckedChange = { choose(style) },
                modifier = Modifier.weight(1f).heightIn(min = 56.dp).semantics { role = Role.RadioButton },
                shapes = when (at) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            ) {
                if (!narrow) Icon(painterResource(icon), null, Modifier.padding(end = 8.dp).size(20.dp))
                Text(stringResource(label), maxLines = 1)
            }
        }
    }
}

@Composable
private fun Colors(state: AppearanceState, change: ((Choice) -> Choice) -> Unit) {
    val guppy = state.choice.guppy.color
    val accent = state.choice.account.accent.takeIf { guppy == null }
    val chosen = when (guppy) {
        LookColor.Picture -> R.string.look_color_picture
        is LookColor.Seed -> R.string.look_color_own
        null -> accent?.text() ?: R.string.look_color_default
    }
    Section(stringResource(R.string.look_color), stringResource(chosen)) {
        FlowRow(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(4.dp), Arrangement.spacedBy(4.dp)) {
            Swatch(stringResource(R.string.look_color_default), Brush.linearGradient(0.5f to Brand.Navy, 0.5f to Brand.Orange), Color.White, guppy == null && accent == null) { change { it.with(null as Accent?) } }
            Swatch(stringResource(R.string.look_color_picture), Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary)), MaterialTheme.colorScheme.onPrimary, guppy == LookColor.Picture, R.drawable.ic_picture) {
                change { it.with(LookColor.Picture) }
            }
            Accent.entries.forEach { one ->
                val color = Color(0xff000000.toInt() or one.rgb)
                Swatch(stringResource(one.text()), Brush.linearGradient(listOf(color, color)), readable(color), accent == one) { change { it.with(one) } }
            }
            Swatch(stringResource(R.string.look_color_own), Brush.sweepGradient(RAINBOW), Color.Black, guppy is LookColor.Seed, R.drawable.ic_pick) {
                // It begins with the colour of now.
                change { it.with(LookColor.Seed(state.look.seed ?: 0xF5821F)) }
            }
        }
        AnimatedVisibility(guppy is LookColor.Seed) {
            FreeColor((guppy as? LookColor.Seed)?.rgb ?: state.look.seed ?: 0) { rgb -> change { it.with(LookColor.Seed(rgb)) } }
        }
        SwitchRow(stringResource(R.string.look_icons), stringResource(R.string.look_icons_text), state.look.themedIcons) { on -> change { it.withThemedIcons(on) } }
    }
}

/** A chosen circle grows into the cookie of Material 3 Expressive. */
@Composable
private fun Swatch(label: String, fill: Brush, onFill: Color, selected: Boolean, icon: Int? = null, choose: () -> Unit) {
    val depth by animateFloatAsState(if (selected) 0.08f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "swatch")
    Box(
        Modifier.size(52.dp).clip(CircleShape).selectable(selected, role = Role.RadioButton, onClick = choose).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Box(Modifier.fillMaxSize().border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), CookieShape(depth.coerceAtLeast(0f))))
        Box(Modifier.size(if (selected) 40.dp else 44.dp).background(fill, CookieShape(depth.coerceAtLeast(0f))), contentAlignment = Alignment.Center) {
            if (selected) {
                Icon(Icons.Filled.Check, null, tint = onFill)
            } else if (icon != null) {
                Icon(painterResource(icon), null, tint = onFill)
            }
        }
    }
}

@Composable
private fun FreeColor(rgb: Int, choose: (Int) -> Unit) {
    val start = remember { FloatArray(3).also { colorToHSV(0xff000000.toInt() or rgb, it) } }
    var hue by rememberSaveable { mutableFloatStateOf(start[0]) }
    var strength by rememberSaveable { mutableFloatStateOf(start[1].coerceIn(MIN_STRENGTH, 1f)) }
    fun send() = choose(HSVToColor(floatArrayOf(hue, strength, 0.85f)) and 0xffffff)
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
            Text(stringResource(R.string.look_hue), style = MaterialTheme.typography.labelLarge)
            ColorSlider(hue, 0f..360f, stringResource(R.string.look_hue), stringResource(nameOf(hue)), Brush.horizontalGradient(RAINBOW)) {
                hue = it
                send()
            }
            Text(stringResource(R.string.look_strength), style = MaterialTheme.typography.labelLarge)
            ColorSlider(
                strength, MIN_STRENGTH..1f, stringResource(R.string.look_strength), "${((strength - MIN_STRENGTH) / (1 - MIN_STRENGTH) * 100).toInt()} %",
                Brush.horizontalGradient(listOf(Color.hsv(hue, MIN_STRENGTH, 0.85f), Color.hsv(hue, 1f, 0.85f))),
            ) {
                strength = it
                send()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColorSlider(value: Float, range: ClosedFloatingPointRange<Float>, label: String, says: String, colors: Brush, onChange: (Float) -> Unit) {
    val state = rememberSliderState(value, trackRange = range)
    Slider(
        state = state,
        onValueChange = {
            state.value = it
            onChange(it)
        },
        modifier = Modifier.semantics {
            contentDescription = label
            stateDescription = says
        },
        track = { Box(Modifier.fillMaxWidth().height(16.dp).background(colors, CircleShape)) },
    )
}

private val FONT_SCALES = listOf(0.85f, 1f, 1.15f, 1.3f, 1.5f, 1.8f, 2f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Reading(aids: Aids, set: (Aids) -> Unit) = Section(stringResource(R.string.look_reading)) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
            val now = FONT_SCALES.indices.minBy { kotlin.math.abs(FONT_SCALES[it] - aids.fontScale) }
            var step by remember(now) { mutableFloatStateOf(now.toFloat()) }
            val label = stringResource(R.string.look_text_size)
            val says = stringResource(R.string.look_percent, (FONT_SCALES[step.roundToInt()] * 100).roundToInt())
            Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, Arrangement.SpaceBetween) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                Text(says, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
            }
            // The whole tablet changes, so not before the finger is lifted.
            Slider(
                step, { step = it },
                Modifier.semantics {
                    contentDescription = label
                    stateDescription = says
                },
                valueRange = 0f..FONT_SCALES.lastIndex.toFloat(),
                steps = FONT_SCALES.size - 2,
                onValueChangeFinished = { set(aids.copy(fontScale = FONT_SCALES[step.roundToInt()])) },
            )
            SwitchRow(stringResource(R.string.look_magnify), stringResource(R.string.look_magnify_text), aids.magnification) { set(aids.copy(magnification = it)) }
        }
    }
}

@Composable
private fun SwitchRow(title: String, text: String, on: Boolean, change: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, role = Role.Switch, onValueChange = change),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
    Switch(on, null)
}

private class Item(val id: String, val name: String, val picture: Picture)

@Composable
private fun Pictures(state: AppearanceState, thumbnail: suspend (Picture, Boolean) -> ImageBitmap?, choose: (String) -> Unit) {
    val school = state.school?.let { Item(AccountLook.SCHOOL_WALLPAPER, stringResource(R.string.look_school), it) }
    // What the school has chosen from a collection is shown once, as in Goldfish OS.
    @Composable
    fun items(ids: List<String>) = ids.map { Item(it, stringResource(wallpaperName(it)), Picture.Collection(it)) }.filter { it.picture != school?.picture }
    Section(stringResource(R.string.look_wallpaper)) {
        Column(Modifier.selectableGroup(), Arrangement.spacedBy(20.dp)) {
            Cards(listOfNotNull(school) + items(Wallpapers.OWN), state.look.picture, thumbnail, choose)
            Text(stringResource(R.string.look_photos), Modifier.semantics { heading() }, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMediumEmphasized)
            Cards(items(Wallpapers.GOLDFISH), state.look.picture, thumbnail, choose)
        }
    }
}

@Composable
private fun Cards(items: List<Item>, chosen: Picture, thumbnail: suspend (Picture, Boolean) -> ImageBitmap?, choose: (String) -> Unit) = BoxWithConstraints {
    val columns = (maxWidth / 170.dp).toInt().coerceIn(2, 4)
    val width: Dp = (maxWidth - 12.dp * (columns - 1)) / columns - 0.5.dp
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(12.dp)) {
        items.forEach { item -> Card(item, item.picture == chosen, Modifier.width(width), thumbnail) { choose(item.id) } }
    }
}

@Composable
private fun Card(item: Item, selected: Boolean, modifier: Modifier, thumbnail: suspend (Picture, Boolean) -> ImageBitmap?, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val picture by produceState<ImageBitmap?>(null, item.picture, dark) { value = thumbnail(item.picture, dark) }
    val corner by animateFloatAsState(if (selected) 32f else 16f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "card")
    val shape = RoundedCornerShape(corner.coerceAtLeast(0f).dp)
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).selectable(selected, role = Role.RadioButton, onClick = choose),
        Arrangement.spacedBy(6.dp),
        Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.6f).clip(shape).background(colors.surfaceContainerHighest)) {
            picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            if (selected) {
                Box(Modifier.fillMaxSize().border(4.dp, colors.primary, shape))
                Box(Modifier.align(Alignment.BottomEnd).padding(10.dp).size(32.dp).background(colors.primary, CookieShape()), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = colors.onPrimary)
                }
            }
        }
        Text(item.name, Modifier.padding(bottom = 4.dp), style = if (selected) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelLarge)
    }
}

private fun readable(on: Color) = if (on.luminance() > 0.179f) Color.Black else Color.White

private const val MIN_STRENGTH = 0.25f
private val RAINBOW = (0..12).map { Color.hsv(it * 30f % 360, 0.75f, 0.95f) }

private fun nameOf(hue: Float): Int = when (hue) {
    in 15f..40f -> Accent.ORANGE
    in 40f..70f -> Accent.YELLOW
    in 70f..160f -> Accent.GREEN
    in 160f..195f -> Accent.TEAL
    in 195f..250f -> Accent.BLUE
    in 250f..300f -> Accent.PURPLE
    in 300f..345f -> Accent.PINK
    else -> Accent.RED
}.text()

private fun Accent.text(): Int = when (this) {
    Accent.BLUE -> R.string.accent_blue
    Accent.TEAL -> R.string.accent_teal
    Accent.GREEN -> R.string.accent_green
    Accent.YELLOW -> R.string.accent_yellow
    Accent.ORANGE -> R.string.accent_orange
    Accent.RED -> R.string.accent_red
    Accent.PINK -> R.string.accent_pink
    Accent.PURPLE -> R.string.accent_purple
    Accent.SLATE -> R.string.accent_slate
}

private fun wallpaperName(id: String): Int = when (id) {
    "goldfish" -> R.string.wallpaper_goldfish
    "reef" -> R.string.wallpaper_reef
    "waves" -> R.string.wallpaper_waves
    "bubbles" -> R.string.wallpaper_bubbles
    "shapes" -> R.string.wallpaper_shapes
    "seabed" -> R.string.wallpaper_seabed
    "lilies" -> R.string.wallpaper_lilies
    "scales" -> R.string.wallpaper_scales
    "beach" -> R.string.wallpaper_beach
    "mountains-sunset" -> R.string.wallpaper_sunset
    "elephant" -> R.string.wallpaper_elephant
    "kitten" -> R.string.wallpaper_kitten
    "mountains-stars" -> R.string.wallpaper_stars
    "flowers" -> R.string.wallpaper_flowers
    "jellyfish" -> R.string.wallpaper_jellyfish
    else -> error("no name for $id")
}
