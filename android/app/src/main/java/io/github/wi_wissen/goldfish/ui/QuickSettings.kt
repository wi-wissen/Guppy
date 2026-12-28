package io.github.wi_wissen.goldfish.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.Sign
import kotlin.math.roundToInt

/** What the teacher has set, two sliders, and tiles, those in use filled. Nothing here lifts a block. */
@Composable
internal fun QuickSettings(state: StartState, actions: StartActions, close: () -> Unit, modifier: Modifier = Modifier) {
    val controls = state.controls
    val on = stringResource(R.string.quick_on)
    val off = stringResource(R.string.quick_off)
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    var raises by remember(state.raise) { mutableStateOf(false) }
    val tiles = buildList<@Composable (Modifier) -> Unit> {
        add { QuickTile(R.drawable.ic_wifi, stringResource(R.string.controls_wifi), wifiText(controls.wifi), controls.wifi != null, it) }
        state.raise?.let { raise -> add { RaiseTile(raise, { raises = !raises }, { actions.raise(null) }, it) } }
        controls.rotates?.let { rotates ->
            add { QuickTile(R.drawable.ic_rotation, stringResource(R.string.controls_rotation), if (rotates) on else off, rotates, it, change = actions.controls.rotates) }
        }
        if (state.canBeDark) add { QuickTile(R.drawable.ic_dark, stringResource(R.string.quick_dark), if (dark) on else off, dark, it, change = actions.dark) }
        state.account?.let { account ->
            val what = stringResource(if (account == Account.SIGN_IN) R.string.files_sign_in else R.string.files_sign_out)
            add { modifier ->
                QuickTile(R.drawable.ic_person, state.who(), what, false, modifier, isButton = true) {
                    close()
                    state.act(actions)
                }
            }
        }
    }
    val single = LocalDensity.current.fontScale > 1.3f
    Column(modifier.padding(if (isPhone()) 14.dp else 20.dp), Arrangement.spacedBy(8.dp)) {
        BlockNotes(state.blocks)
        QuickLevel(stringResource(R.string.controls_brightness), R.drawable.ic_light, controls.brightness, 1f, actions.controls.brightness)
        controls.sound?.let { sound ->
            val icon = if (sound == 0) R.drawable.ic_sound_off else R.drawable.ic_sound
            QuickLevel(stringResource(R.string.controls_sound), icon, sound.toFloat(), controls.soundSteps.toFloat()) { actions.controls.sound(it.roundToInt()) }
        }
        tiles.chunked(if (single) 1 else 2).forEachIndexed { at, row ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                row.forEach { it(Modifier.weight(1f)) }
                if (row.size == 1 && !single) Box(Modifier.weight(1f))
            }
            if (raises && at == (if (single) 1 else 0)) Signs { raises = false; actions.raise(it) }
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val battery = controls.battery?.let { stringResource(R.string.quick_battery, stringResource(if (controls.charging) R.string.controls_charging else R.string.controls_percent, it)) }
            Text(listOfNotNull(state.date, battery).joinToString(" · "), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            if (state.settings) {
                val label = stringResource(R.string.settings_title)
                FilledTonalIconButton({ close(); actions.settings() }, Modifier.semantics { contentDescription = label }) { Icon(painterResource(R.drawable.ic_settings), null) }
            }
        }
    }
}

/** "Melden": opens the choices below it, or takes back what is raised. Without a teacher it only says so. */
@Composable
private fun RaiseTile(raise: RaiseState, choose: () -> Unit, takeBack: () -> Unit, modifier: Modifier) {
    val sign = raise.raised
    when {
        sign != null -> QuickTile(sign.icon(), sign.label(), stringResource(R.string.sign_raised), true, modifier, isButton = true) { takeBack() }
        raise.connected -> QuickTile(Sign.QUESTION.icon(), stringResource(R.string.sign_menu), stringResource(R.string.sign_examples), false, modifier, isButton = true) { choose() }
        else -> QuickTile(Sign.QUESTION.icon(), stringResource(R.string.sign_menu), stringResource(R.string.sign_nobody), false, modifier)
    }
}

@Composable
private fun Signs(choose: (Sign) -> Unit) = FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    Sign.entries.forEach { sign ->
        AssistChip({ choose(sign) }, { Text(sign.label()) }, Modifier.heightIn(min = 48.dp), leadingIcon = { Icon(painterResource(sign.icon()), null, Modifier.size(18.dp)) })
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
