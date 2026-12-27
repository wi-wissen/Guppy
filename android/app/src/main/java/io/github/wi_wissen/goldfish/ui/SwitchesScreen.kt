package io.github.wi_wissen.goldfish.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.setup.GuidedSwitch

private class SwitchTexts(@StringRes val name: Int, @StringRes val purpose: Int, @StringRes val how: Int)

private val GuidedSwitch.texts
    get() = when (this) {
        GuidedSwitch.REMOTE_CONTROL ->
            SwitchTexts(R.string.switch_remote_control, R.string.switch_remote_control_text, R.string.switch_remote_control_how)
        GuidedSwitch.NOTIFICATIONS ->
            SwitchTexts(R.string.switch_notifications, R.string.switch_notifications_text, R.string.switch_notifications_how)
    }

/** The last step of every setup. There is no way past it but the switches, or an admin who gives the setup up. */
@Composable
fun SwitchesScreen(name: String, missing: List<GuidedSwitch>, onOpen: (GuidedSwitch) -> Unit, onAdmin: () -> Unit) {
    val next = missing.first()
    FullScreen(R.drawable.mark_dark, stringResource(R.string.switches_title), stringResource(R.string.switches_text, name)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GuidedSwitch.entries.forEach { SwitchRow(it, on = it !in missing) }
        }
        Text(stringResource(next.texts.how), color = Color.White, textAlign = TextAlign.Center)
        Button({ onOpen(next) }, colors = ButtonDefaults.buttonColors(Brand.Amber, Brand.DeepNavy)) {
            Text(stringResource(R.string.switches_open))
        }
        TextButton(onAdmin, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
            Text(stringResource(R.string.admin_title))
        }
    }
}

/** Shows the state only: the switch itself is on Android's page. */
@Composable
private fun SwitchRow(switch: GuidedSwitch, on: Boolean) {
    val name = stringResource(switch.texts.name)
    val purpose = stringResource(switch.texts.purpose)
    val state = stringResource(if (on) R.string.switch_on else R.string.switch_missing)
    Surface(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "$name: $state. $purpose" },
        color = Color.White.copy(alpha = 0.1f),
        contentColor = Color.White,
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(purpose, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium)
            }
            Text(state, color = if (on) Color.White else Brand.Amber, style = MaterialTheme.typography.labelLarge)
        }
    }
}
