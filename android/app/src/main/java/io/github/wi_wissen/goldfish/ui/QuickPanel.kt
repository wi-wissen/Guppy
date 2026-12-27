package io.github.wi_wissen.goldfish.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import kotlin.math.roundToInt

/** Guppy's quick settings, where Android's are closed: from the top, as Android opens them. */
@Composable
internal fun QuickPanel(open: Boolean, state: StartState, actions: StartActions, close: () -> Unit) {
    BackHandler(open, close)
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f)).pointerInput(Unit) { detectTapGestures { close() } })
    }
    val motion = MaterialTheme.motionScheme
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopEnd) {
        AnimatedVisibility(open, enter = slideInVertically(motion.defaultSpatialSpec()) { -it } + fadeIn(), exit = slideOutVertically(motion.fastSpatialSpec()) { -it } + fadeOut()) {
            val title = stringResource(R.string.quick_title)
            Surface(
                Modifier.padding(horizontal = if (isPhone()) 8.dp else 24.dp, vertical = 8.dp).widthIn(max = 440.dp).semantics { paneTitle = title }.pointerInput(Unit) { detectTapGestures { } },
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(32.dp),
            ) { QuickSettings(state, actions, close) }
        }
    }
}

/** Two sliders and tiles, those in use filled. The same at the clock of the desktop. */
@Composable
internal fun QuickSettings(state: StartState, actions: StartActions, close: () -> Unit, above: @Composable () -> Unit = {}) {
    val controls = state.controls
    val on = stringResource(R.string.quick_on)
    val off = stringResource(R.string.quick_off)
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val tiles = buildList<@Composable (Modifier) -> Unit> {
        add { QuickTile(R.drawable.ic_wifi, stringResource(R.string.controls_wifi), wifiText(controls.wifi), controls.wifi != null, it) }
        controls.rotates?.let { rotates ->
            add { QuickTile(R.drawable.ic_rotation, stringResource(R.string.controls_rotation), if (rotates) on else off, rotates, it, change = actions.controls.rotates) }
        }
        if (state.canBeDark) add { QuickTile(R.drawable.ic_dark, stringResource(R.string.quick_dark), if (dark) on else off, dark, it, change = actions.dark) }
        state.projector?.let { (connected) ->
            add { modifier ->
                QuickTile(R.drawable.ic_desktop, stringResource(R.string.projector_title), connected ?: off, connected != null, modifier, isButton = true) {
                    close()
                    actions.projector()
                }
            }
        }
        if (state.files) {
            val person = state.user ?: stringResource(R.string.start_guest)
            val what = stringResource(if (state.user == null) R.string.files_sign_in else R.string.files_sign_out)
            add { modifier ->
                QuickTile(R.drawable.ic_person, person, what, false, modifier, isButton = true) {
                    close()
                    if (state.user == null) actions.files() else actions.signOut()
                }
            }
        }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(if (isPhone()) 14.dp else 20.dp), Arrangement.spacedBy(8.dp)) {
        above()
        QuickLevel(stringResource(R.string.controls_brightness), R.drawable.ic_light, controls.brightness, 1f, actions.controls.brightness)
        controls.sound?.let { sound ->
            val icon = if (sound == 0) R.drawable.ic_sound_off else R.drawable.ic_sound
            QuickLevel(stringResource(R.string.controls_sound), icon, sound.toFloat(), controls.soundSteps.toFloat()) { actions.controls.sound(it.roundToInt()) }
        }
        tiles.chunked(if (LocalDensity.current.fontScale > 1.3f) 1 else 2).forEach { row ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                row.forEach { it(Modifier.weight(1f)) }
                if (row.size == 1 && LocalDensity.current.fontScale <= 1.3f) Box(Modifier.weight(1f))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val battery = controls.battery?.let { stringResource(R.string.quick_battery, stringResource(if (controls.charging) R.string.controls_charging else R.string.controls_percent, it)) }
            Text(battery.orEmpty(), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            if (state.settings) {
                val label = stringResource(R.string.settings_title)
                FilledTonalIconButton({ close(); actions.settings() }, Modifier.semantics { contentDescription = label }) { Icon(painterResource(R.drawable.ic_settings), null) }
            }
        }
    }
}

/** Without [change] it only shows something. */
@Composable
private fun QuickTile(icon: Int, title: String, text: String, on: Boolean, modifier: Modifier, isButton: Boolean = false, change: ((Boolean) -> Unit)? = null) {
    // Round while it is off, as Android's own since 16.
    val corner by animateDpAsState(if (on) 24.dp else 36.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "tile")
    val color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val touch = when {
        change == null -> Modifier.semantics(mergeDescendants = true) { }
        isButton -> Modifier.clickable(role = Role.Button) { change(true) }
        else -> Modifier.toggleable(on, role = Role.Switch, onValueChange = change)
    }
    Row(
        modifier.heightIn(min = 72.dp).clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest).then(touch).padding(horizontal = if (isPhone()) 14.dp else 18.dp, vertical = 10.dp),
        Arrangement.spacedBy(if (isPhone()) 10.dp else 14.dp),
        Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = color)
        Column {
            Text(title, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(text, color = color, style = MaterialTheme.typography.bodySmall)
        }
    }
}
