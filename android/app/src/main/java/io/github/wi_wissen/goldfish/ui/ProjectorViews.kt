package io.github.wi_wissen.goldfish.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R

/** Before connecting, and while [connected] to end it. [refused]: this tablet does not open the choice from here. */
@Composable
fun ProjectorDialog(connected: String?, refused: Boolean, onGoOn: () -> Unit, onDisconnect: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.projector_title)) },
        text = {
            Text(
                when {
                    connected != null -> stringResource(R.string.projector_connected, connected)
                    refused -> stringResource(R.string.projector_refused)
                    else -> stringResource(R.string.projector_text)
                },
            )
        },
        confirmButton = {
            when {
                connected != null -> Button(onDisconnect) { Text(stringResource(R.string.projector_disconnect)) }
                !refused -> Button(onGoOn) { Text(stringResource(R.string.projector_choose)) }
            }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(if (refused) R.string.close else R.string.cancel)) } },
    )
}

/** Android ends a wireless display as soon as a recording starts, and the class sees the screen by a recording. */
@Composable
fun ShowEndsProjectorDialog(name: String, onShow: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.projector_ends_title)) },
        text = { Text(stringResource(R.string.projector_ends_text, name)) },
        confirmButton = { Button(onShow) { Text(stringResource(R.string.show_start)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Above the classroom page while the class can see it, on a second display or by "Bildschirm zeigen": why the pictures of the pupils are covered. */
@Composable
fun PicturesCovered(onShow: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.pictures_covered), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            TextButton(onShow) { Text(stringResource(R.string.pictures_covered_show)) }
        }
    }
}
