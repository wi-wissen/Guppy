package io.github.wi_wissen.goldfish.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.setup.GuidedSwitch

/** Waits for the cable. With a [name] the computer is at work: large, so that nobody mixes up the tablets on the table. */
@Composable
fun StationScreen(name: String?, open: Boolean, version: String, onOpen: () -> Unit) {
    val view = LocalView.current
    DisposableEffect(open) {
        view.keepScreenOn = open // Android's question comes only to a screen that is on
        onDispose { view.keepScreenOn = false }
    }
    if (name != null) {
        FullScreen(R.drawable.mark_dark, name, stringResource(R.string.need_waiting)) { }
        return
    }
    FullScreen(R.drawable.mark_dark, stringResource(R.string.station_title), stringResource(if (open) R.string.station_text else R.string.station_closed)) {
        if (open) {
            Text(stringResource(R.string.station_question), color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        } else {
            Button(onOpen, ButtonDefaults.shapes()) { Text(stringResource(R.string.station_open)) }
        }
        Text(stringResource(R.string.need_version, version), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

/** After the first reset, until somebody has seen it: which tablet this is. [missing] can follow at any time. */
@Composable
fun NamedScreen(name: String, missing: List<GuidedSwitch>, onDone: () -> Unit, onAdmin: () -> Unit) {
    FullScreen(R.drawable.mark_dark, name, stringResource(R.string.station_done)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onDone, ButtonDefaults.shapes()) { Text(stringResource(R.string.station_seen)) }
            if (missing.isNotEmpty()) {
                val names = missing.map {
                    stringResource(if (it == GuidedSwitch.REMOTE_CONTROL) R.string.switch_remote_control else R.string.switch_notifications)
                }
                Text(
                    stringResource(R.string.station_extras, names.joinToString()),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                TextButton(onAdmin, ButtonDefaults.shapes()) { Text(stringResource(R.string.admin_title)) }
            }
        }
    }
}
