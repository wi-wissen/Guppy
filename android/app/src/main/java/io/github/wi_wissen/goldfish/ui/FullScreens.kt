package io.github.wi_wissen.goldfish.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.reset.ResetStepId

private val DeepWater = Brush.verticalGradient(listOf(Brand.Navy, Brand.DeepNavy))

@Composable
private fun FullScreen(@DrawableRes picture: Int, title: String, text: String, below: @Composable ColumnScope.() -> Unit = {}) {
    Box(Modifier.fillMaxSize().background(DeepWater), contentAlignment = Alignment.Center) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(32.dp).widthIn(max = 560.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Image(painterResource(picture), null, Modifier.size(144.dp))
            Text(
                title,
                color = Color.White,
                style = MaterialTheme.typography.headlineLarge,
                textAlign = TextAlign.Center,
            )
            Text(
                text,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            below()
        }
    }
}

/** "Tablet wird vorbereitet", over everything while the tablet is emptied. */
@Composable
fun CoverScreen(state: ResetState.Running, saving: Boolean = false) {
    val text = when (state.step) {
        ResetStepId.APPS, null -> if (saving) R.string.files_signing_out else R.string.cover_apps
        ResetStepId.STORAGE, ResetStepId.MEDIA_LIST -> R.string.cover_storage
        else -> R.string.cover_settings
    }
    FullScreen(R.drawable.mark_dark, stringResource(R.string.cover_title), stringResource(text)) {
        LinearProgressIndicator(
            progress = { if (state.total == 0) 0f else state.done.toFloat() / state.total },
            modifier = Modifier.padding(top = 16.dp).width(320.dp),
            color = Brand.Orange,
            trackColor = Color.White.copy(alpha = 0.15f),
        )
    }
}

@Composable
fun LockScreen() {
    FullScreen(R.drawable.mark_dark, stringResource(R.string.lock_title), stringResource(R.string.lock_text)) {
        Icon(Icons.Filled.Lock, null, Modifier.padding(top = 8.dp).size(40.dp), tint = Brand.Amber)
    }
}

/** Before the setup over USB. */
@Composable
fun SetupNeededScreen(version: String, connected: Boolean) {
    FullScreen(
        R.drawable.mark_dark,
        stringResource(R.string.need_title),
        stringResource(if (connected) R.string.need_waiting else R.string.need_text),
    ) {
        Text(
            stringResource(R.string.need_version, version),
            color = Color.White.copy(alpha = 0.6f),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The stored configuration is damaged. The admin password still opens the way out. */
@Composable
fun BrokenScreen(onAdmin: () -> Unit) {
    FullScreen(R.drawable.mark_dark, stringResource(R.string.broken_title), stringResource(R.string.broken_text)) {
        Button(onAdmin, colors = ButtonDefaults.buttonColors(Brand.Amber, Brand.DeepNavy)) {
            Text(stringResource(R.string.admin_title))
        }
    }
}

/** The reset does not get to its end. The tablet stays closed; a restart tries again. */
@Composable
fun StuckScreen(onRestart: () -> Unit, onAdmin: () -> Unit) {
    FullScreen(R.drawable.mark_dark, stringResource(R.string.stuck_title), stringResource(R.string.stuck_text)) {
        Button(onRestart, colors = ButtonDefaults.buttonColors(Brand.Amber, Brand.DeepNavy)) {
            Text(stringResource(R.string.management_reboot))
        }
        TextButton(onAdmin, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
            Text(stringResource(R.string.admin_title))
        }
    }
}
