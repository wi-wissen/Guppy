package io.github.wi_wissen.goldfish.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.BuildConfig
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.ClassroomDevice
import io.github.wi_wissen.goldfish.classroom.KIOSK_ICON_SIZE
import io.github.wi_wissen.goldfish.classroom.Restriction
import java.text.Collator

/** An app or a website: for a teacher they are the same. */
private class Choosable(val key: String, val label: String, val isPage: Boolean)

/** What stays on [devices], and for how long. A tablet without a chosen item gets the others. */
@Composable
fun KioskDialog(devices: List<ClassroomDevice>, icons: Map<String, IntArray>, close: () -> Unit, start: (Restriction, Int) -> Unit) {
    val items = remember(devices) {
        val apps = devices.flatMap { it.kioskApps }.map { Choosable(it.packageName, it.label, false) }
        val pages = devices.flatMap { it.kioskOffers.pages }.map { Choosable(it.address, it.label, true) }
        (apps + pages).distinctBy { it.key }.sortedWith(compareBy(Collator.getInstance()) { it.label })
    }
    // The start page and the lists of the school; the last one, null, is the teacher's own choice.
    val named = remember(devices) {
        listOfNotNull(Restriction(home = true).takeIf { devices.any { it.kioskOffers.home } }) +
            devices.flatMap { it.kioskOffers.sets }.distinct().map { Restriction(set = it) }
    }
    var wanted by remember { mutableStateOf(named.firstOrNull()) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    var minutes by remember { mutableIntStateOf(MINUTES[3]) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.start_kiosk)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(if (items.isEmpty() && named.isEmpty()) R.string.kiosk_dialog_none else R.string.kiosk_dialog_text), Modifier.padding(bottom = 8.dp))
                if (named.isNotEmpty()) {
                    (named + null).forEach { option ->
                        Row(
                            Modifier.fillMaxWidth().selectable(wanted == option, role = Role.RadioButton) { wanted = option }.heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(wanted == option, null)
                            Text(option?.title() ?: stringResource(R.string.kiosk_own), Modifier.padding(start = 12.dp))
                        }
                    }
                }
                if (wanted == null) {
                    items.forEach { item ->
                        val on = item.key in chosen
                        Row(
                            Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { chosen = if (it) chosen + item.key else chosen - item.key }
                                .padding(start = if (named.isEmpty()) 0.dp else 24.dp).heightIn(min = 48.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(on, null)
                            ChoosableIcon(item.label, icons[item.key])
                            Text(item.label)
                        }
                    }
                }
                // Said where it is decided. A tablet without "Meine Dateien" among its offers knows no such rule.
                if (wanted == null && items.any { it.key == BuildConfig.APPLICATION_ID } && BuildConfig.APPLICATION_ID !in chosen) {
                    Text(
                        stringResource(R.string.kiosk_without_files), Modifier.padding(top = 8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(stringResource(R.string.kiosk_duration), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MINUTES.forEach { FilterChip(minutes == it, { minutes = it }, { Text(stringResource(R.string.kiosk_minutes, it)) }) }
                }
            }
        },
        confirmButton = {
            Button(
                {
                    val (pages, apps) = items.filter { it.key in chosen }.partition { it.isPage }
                    start(wanted ?: Restriction(apps.map { it.key }, pages.map { it.key }), minutes)
                },
                enabled = wanted != null || items.any { it.key in chosen },
            ) { Text(stringResource(R.string.start)) }
        },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The name of the start page or of a list; null for single apps and websites. */
@Composable
fun Restriction.title(): String? = if (home) stringResource(R.string.kiosk_home) else set.ifEmpty { null }

/** From the tablet, or the first letter while there is none. */
@Composable
private fun ChoosableIcon(label: String, pixels: IntArray?) {
    val picture = remember(pixels) { pixels?.let { Bitmap.createBitmap(it, KIOSK_ICON_SIZE, KIOSK_ICON_SIZE, Bitmap.Config.ARGB_8888).asImageBitmap() } }
    if (picture != null) return Image(picture, null, Modifier.size(32.dp))
    Box(Modifier.size(32.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(10.dp)).clearAndSetSemantics { }, Alignment.Center) {
        Text(label.take(1).uppercase(), color = MaterialTheme.colorScheme.onSecondaryContainer, fontWeight = FontWeight.Bold)
    }
}

private val MINUTES = listOf(15, 30, 45, 60, 90, 120)
