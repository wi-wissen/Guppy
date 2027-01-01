package io.github.wi_wissen.goldfish.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.config.UpdateProgress
import io.github.wi_wissen.goldfish.config.Versions
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Android and Guppy, each with what is known about its updates. What is wrong is a mark, and the sentence comes when it is tapped. */
@Composable
fun VersionLines(versions: Versions, today: LocalDate = LocalDate.now()) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val android = versions.androidProgress?.let { progress ->
        val since = versions.waitingSince?.takeIf { progress == UpdateProgress.WAITING }
        if (since != null) stringResource(R.string.version_waiting_since, date(since, "dMMMMy")) else stringResource(progress.androidText())
    }
    val end = versions.supportEnd?.takeIf { versions.isUnsupported(today) }
    val problems = listOfNotNull(
        end?.let { stringResource(R.string.version_unsupported, versions.android, date(it, "MMMMy")) },
        if (versions.isPatchOld(today)) stringResource(R.string.version_patch_old) else null,
    )
    var reading by rememberSaveable { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Line(stringResource(R.string.version_android, versions.android), listOfNotNull(android, versions.patch?.let { stringResource(R.string.version_patch, date(it, "dMMMMy")) }))
        if (problems.isNotEmpty()) {
            val label = stringResource(R.string.version_problem)
            IconButton({ reading = true }, Modifier.semantics { contentDescription = label }) {
                Surface(color = Brand.Amber, contentColor = Brand.DeepNavy, shape = CircleShape) { Icon(Icons.Filled.Warning, null, Modifier.padding(5.dp).size(18.dp)) }
            }
        }
    }
    Line(versions.app, listOfNotNull(versions.appProgress?.let { stringResource(it.appText()) }))
    if (reading) AlertDialog(
        onDismissRequest = { reading = false },
        title = { Text(stringResource(R.string.version_android, versions.android)) },
        text = { Text(problems.joinToString("\n\n")) },
        confirmButton = { TextButton({ reading = false }) { Text(stringResource(R.string.close)) } },
    )
}

private fun UpdateProgress.androidText() = when (this) {
    UpdateProgress.CURRENT -> R.string.version_none_waiting
    UpdateProgress.WAITING, UpdateProgress.LOADING -> R.string.version_waiting
    UpdateProgress.INSTALLING -> R.string.version_installing
}

private fun UpdateProgress.appText() = when (this) {
    UpdateProgress.CURRENT -> R.string.version_current
    UpdateProgress.LOADING -> R.string.version_loading
    UpdateProgress.WAITING, UpdateProgress.INSTALLING -> R.string.version_waiting
}

@Composable
private fun date(date: LocalDate, parts: String): String {
    val locale = LocalConfiguration.current.locales[0]
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, parts), locale).format(date)
}

@Composable
private fun Line(title: String, lines: List<String>) = Column {
    Text(title)
    lines.forEach { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
}

/** An update of Android restarts the tablet, and nobody knows when. */
@Composable
fun UpdateDialog(whom: String, close: () -> Unit, update: () -> Unit) = AlertDialog(
    onDismissRequest = close,
    title = { Text(stringResource(R.string.ask_update, whom)) },
    text = { Text(stringResource(R.string.ask_update_text)) },
    confirmButton = { Button(update) { Text(stringResource(R.string.update_now)) } },
    dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
)
