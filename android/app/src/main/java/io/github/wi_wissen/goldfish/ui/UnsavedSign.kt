package io.github.wi_wissen.goldfish.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.files.Unsaved
import io.github.wi_wissen.goldfish.files.text

/** Files that are not on the drive yet: on their way, or refused. */
@Composable
fun UnsavedSign(unsaved: Unsaved, again: () -> Unit, modifier: Modifier = Modifier) {
    if (unsaved.failed.isNotEmpty()) {
        val more = unsaved.failed.size - NAMES
        val names = unsaved.failed.take(NAMES).joinToString() + if (more > 0) " " + pluralStringResource(R.plurals.files_more, more, more) else ""
        Sign(stringResource(R.string.files_not_saved), listOfNotNull(names, unsaved.problem?.let { stringResource(it.text()) }), stringResource(R.string.files_again), again, modifier)
    } else if (unsaved.waiting > 0) {
        Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.extraLarge) {
            Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(pluralStringResource(R.plurals.files_waiting, unsaved.waiting, unsaved.waiting), Modifier.padding(start = 16.dp))
            }
        }
    }
}

/** Without names: the files were those of the person before. */
@Composable
fun LostSign(seen: () -> Unit, modifier: Modifier = Modifier) =
    Sign(stringResource(R.string.files_lost_before), emptyList(), stringResource(R.string.files_lost_ok), seen, modifier)

@Composable
fun CutOffSign(signIn: () -> Unit, modifier: Modifier = Modifier) =
    Sign(stringResource(R.string.files_cut_off), emptyList(), stringResource(R.string.files_sign_in), signIn, modifier)

@Composable
private fun Sign(title: String, lines: List<String>, button: String, onClick: () -> Unit, modifier: Modifier) {
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer, shape = MaterialTheme.shapes.extraLarge) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, null, Modifier.size(20.dp))
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text(title, fontWeight = FontWeight.Medium)
                lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            TextButton(onClick, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onTertiaryContainer)) { Text(button) }
        }
    }
}

private const val NAMES = 3
