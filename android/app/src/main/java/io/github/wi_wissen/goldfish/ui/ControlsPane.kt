package io.github.wi_wissen.goldfish.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.controls.ControlsState
import io.github.wi_wissen.goldfish.controls.DeviceControls
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

class ControlsActions(
    val sound: (Int) -> Unit = {},
    val brightness: (Float) -> Unit = {},
    val rotates: (Boolean) -> Unit = {},
)

fun DeviceControls.actions() = ControlsActions(::setSound, ::setBrightness, ::setRotates)

/** Volume, brightness and rotation; Wi-Fi and battery are only shown. The same in "Einstellungen" and at the clock of the desktop. */
@Composable
fun ControlsPane(state: ControlsState, actions: ControlsActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp)) {
        state.sound?.let { sound ->
            Level(
                stringResource(R.string.controls_sound),
                if (sound == 0) R.drawable.ic_sound_off else R.drawable.ic_sound,
                sound.toFloat(),
                state.soundSteps.toFloat(),
            ) { actions.sound(it.roundToInt()) }
        }
        Level(stringResource(R.string.controls_brightness), R.drawable.ic_light, state.brightness, 1f, actions.brightness)
        state.rotates?.let { Rotation(it, actions.rotates) }
        Fact(R.drawable.ic_wifi, stringResource(R.string.controls_wifi), wifiText(state.wifi))
        state.battery?.let {
            Fact(R.drawable.ic_battery, stringResource(R.string.controls_battery), stringResource(if (state.charging) R.string.controls_charging else R.string.controls_percent, it))
        }
    }
}

@Composable
private fun Level(name: String, icon: Int, value: Float, most: Float, change: (Float) -> Unit) = Column {
    var shown by remember { mutableStateOf(value) }
    Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text(percent(shown / most), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    }
    Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        LevelSlider(name, value, most, 32.dp, Modifier.weight(1f), { shown = it }, change)
    }
}

/** As in Android's quick settings: thick, with its sign inside. */
@Composable
internal fun QuickLevel(name: String, icon: Int, value: Float, most: Float, change: (Float) -> Unit) = Box(contentAlignment = Alignment.CenterStart) {
    var shown by remember { mutableStateOf(value) }
    LevelSlider(name, value, most, 48.dp, Modifier.fillMaxWidth(), { shown = it }, change)
    // Below that the handle would stand on it.
    if (shown / most > 0.16f) Icon(painterResource(icon), null, Modifier.padding(start = 14.dp).size(22.dp), tint = MaterialTheme.colorScheme.onPrimary)
}

@Composable
private fun percent(part: Float) = stringResource(R.string.controls_percent, (part * 100).roundToInt())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LevelSlider(name: String, value: Float, most: Float, height: Dp, modifier: Modifier, show: (Float) -> Unit, change: (Float) -> Unit) {
    // While a finger is on it, the slider follows the finger and not what Android reports a moment later.
    var held by remember { mutableStateOf<Float?>(null) }
    var released by remember { mutableStateOf(false) }
    LaunchedEffect(released) {
        if (!released) return@LaunchedEffect
        delay(300) // until Android has reported the last change
        held = null
        released = false
    }
    val shown = held ?: value
    val percent = percent(shown / most)
    val source = remember { MutableInteractionSource() }
    val slider = remember(most) { SliderState(value, trackRange = 0f..most) }
    SideEffect {
        slider.value = shown
        show(shown)
    }
    Slider(
        slider,
        {
            released = false
            held = it
            change(it)
        },
        modifier.semantics {
            contentDescription = name
            stateDescription = percent
        },
        onValueChangeFinished = { released = true },
        interactionSource = source,
        thumb = { SliderDefaults.Thumb(source, thumbSize = DpSize(4.dp, height + 12.dp)) },
        track = { SliderDefaults.Track(it, height / 3, Modifier.height(height), drawStopIndicator = null) },
    )
}

@Composable
private fun Rotation(on: Boolean, change: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, role = Role.Switch, onValueChange = change),
    Arrangement.spacedBy(16.dp),
    Alignment.CenterVertically,
) {
    Icon(painterResource(R.drawable.ic_rotation), null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(stringResource(R.string.controls_rotation), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
    Switch(on, null)
}

@Composable
private fun Fact(icon: Int, name: String, value: String) = Row(
    Modifier.fillMaxWidth().semantics(mergeDescendants = true) { },
    Arrangement.spacedBy(16.dp),
    Alignment.CenterVertically,
) {
    Icon(painterResource(icon), null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
    Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
}

@Composable
internal fun wifiText(wifi: ControlsState.Wifi?) = stringResource(
    when (wifi) {
        ControlsState.Wifi.INTERNET -> R.string.controls_wifi_on
        ControlsState.Wifi.NO_INTERNET -> R.string.controls_wifi_no_internet
        null -> R.string.controls_wifi_off
    },
)
