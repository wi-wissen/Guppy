package io.github.wi_wissen.goldfish.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.apps.ArchiveProblem
import io.github.wi_wissen.goldfish.apps.HandProblem
import io.github.wi_wissen.goldfish.apps.HandState

/** "App installieren": what is in the file, who signed it, and how it went. */
@Composable
internal fun HandDialog(state: HandState, actions: AdminActions) {
    val isBusy = state is HandState.Reading || state is HandState.Installing
    AlertDialog(
        onDismissRequest = { if (!isBusy) actions.dismissApp() },
        title = {
            Text(
                when (state) {
                    is HandState.Ready -> state.label
                    is HandState.Installing -> state.label
                    is HandState.Done -> state.label
                    HandState.Reading, is HandState.Failed -> stringResource(R.string.hand_title)
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (state) {
                    HandState.Reading -> Busy(R.string.hand_reading)
                    is HandState.Installing -> Busy(R.string.app_installing)
                    is HandState.Done -> Text(stringResource(R.string.hand_done, state.version))
                    is HandState.Failed -> Text(stringResource(state.problem.text()))
                    is HandState.Ready -> Ready(state)
                }
            }
        },
        confirmButton = {
            when (state) {
                is HandState.Ready -> Button(actions::installApp) { Text(stringResource(R.string.hand_install)) }
                is HandState.Done, is HandState.Failed -> TextButton(actions::dismissApp) { Text(stringResource(R.string.close)) }
                else -> Unit
            }
        },
        dismissButton = { if (state is HandState.Ready) TextButton(actions::dismissApp) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Busy(text: Int) {
    Text(stringResource(text))
    LinearProgressIndicator(Modifier.fillMaxWidth())
}

@Composable
private fun Ready(state: HandState.Ready) {
    val version = state.facts.versionName
    Text(state.facts.packageName, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(if (state.installed == null) stringResource(R.string.hand_version, version) else stringResource(R.string.hand_update, state.installed, version))
    if (state.parts > 0) Text(pluralStringResource(R.plurals.hand_parts, state.parts + 1, state.parts + 1))
    if (state.extras > 0) Text(pluralStringResource(R.plurals.hand_extras, state.extras, state.extras))
    Text(stringResource(if (state.known) R.string.hand_signer_known else R.string.hand_signer_new))
    // In groups, to compare it with what the publisher names.
    if (!state.known) state.facts.signers.forEach { Text(it.chunked(4).joinToString(" "), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
    Text(stringResource(R.string.hand_permission), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun HandProblem.text(): Int = when (this) {
    is HandProblem.File -> when (problem) {
        ArchiveProblem.DAMAGED -> R.string.hand_damaged
        ArchiveProblem.ENCRYPTED -> R.string.hand_encrypted
        ArchiveProblem.TOO_LARGE -> R.string.hand_too_large
        ArchiveProblem.NO_SPACE -> R.string.hand_no_space
        ArchiveProblem.ONLY_A_PART -> R.string.hand_only_a_part
        ArchiveProblem.MIXED -> R.string.hand_mixed
        ArchiveProblem.WRONG_PROCESSOR -> R.string.app_wrong_processor
        ArchiveProblem.TOO_OLD_ANDROID -> R.string.hand_too_old
    }
    HandProblem.OtherSigner -> R.string.hand_other_signer
    HandProblem.Older -> R.string.hand_older
    HandProblem.Refused -> R.string.app_refused
    HandProblem.NoExtraFiles -> R.string.app_no_extra_files
    HandProblem.Guppy -> R.string.hand_guppy
}
