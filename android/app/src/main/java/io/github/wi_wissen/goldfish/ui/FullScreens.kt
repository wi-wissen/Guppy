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
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

@Composable
internal fun FullScreen(@DrawableRes picture: Int, title: String, text: String?, above: @Composable ColumnScope.() -> Unit = {}, below: @Composable ColumnScope.() -> Unit = {}) = AlwaysDark {
    val colors = MaterialTheme.colorScheme
    val low = isLow()
    Box(Modifier.fillMaxSize().background(colors.surface), contentAlignment = Alignment.Center) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(if (low) 12.dp else 32.dp).widthIn(max = 560.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (low) 6.dp else 16.dp),
        ) {
            above()
            Box(Modifier.size(if (low) 112.dp else 208.dp).background(colors.secondaryContainer, CookieShape(lobes = 12, depth = 0.045f)), contentAlignment = Alignment.Center) {
                Image(painterResource(picture), null, Modifier.size(if (low) 74.dp else 136.dp))
            }
            Text(
                title,
                color = colors.onSurface,
                style = MaterialTheme.typography.headlineLargeEmphasized,
                textAlign = TextAlign.Center,
            )
            if (text != null) {
                Text(
                    text,
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
            below()
        }
    }
}

/** "Tablet wird vorbereitet", over everything while the tablet is emptied. */
@Composable
fun CoverScreen(state: ResetState.Running, saving: Boolean = false) {
    val text = when (state.step) {
        ResetStepId.APPS, ResetStepId.WEB_APPS, null -> if (saving) R.string.files_signing_out else R.string.cover_apps
        ResetStepId.STORAGE, ResetStepId.MEDIA_LIST -> R.string.cover_storage
        else -> R.string.cover_settings
    }
    FullScreen(R.drawable.mark_dark, stringResource(R.string.cover_title), stringResource(text)) {
        LinearWavyProgressIndicator(
            progress = { if (state.total == 0) 0f else state.done.toFloat() / state.total },
            modifier = Modifier.padding(top = 16.dp).width(320.dp),
        )
    }
}

/** Above LocalSend for some seconds, while it gets the name of the tablet. */
@Composable
fun PreparingScreen() = FullScreen(R.drawable.mark_dark, stringResource(R.string.localsend_preparing), stringResource(R.string.localsend_preparing_text)) {
    LinearWavyProgressIndicator(Modifier.padding(top = 16.dp).width(320.dp))
}

/** With the time on top, as on Android's own lock screen. */
@Composable
fun LockScreen(now: Pair<String, String> = rememberNow()) {
    val (time, date) = now
    val clock: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.padding(bottom = if (isLow()) 4.dp else 16.dp).semantics(mergeDescendants = true) { }, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(time, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.displayLargeEmphasized)
            Text(date, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleLarge)
        }
    }
    FullScreen(R.drawable.mark_dark, stringResource(R.string.lock_title), null, clock) {
        Icon(Icons.Filled.Lock, null, Modifier.padding(top = 8.dp).size(40.dp), tint = MaterialTheme.colorScheme.primary)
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
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The stored configuration is damaged. The admin password still opens the way out. */
@Composable
fun BrokenScreen(onAdmin: () -> Unit) {
    FullScreen(R.drawable.mark_dark, stringResource(R.string.broken_title), stringResource(R.string.broken_text)) {
        Button(onAdmin, ButtonDefaults.shapes()) {
            Text(stringResource(R.string.admin_title))
        }
    }
}

/** The sign-in was lost. The same person goes on after signing in, for everybody else the tablet is emptied first. */
@Composable
fun CutOffScreen(onSignIn: () -> Unit, onEmpty: () -> Unit) {
    FullScreen(R.drawable.mark_dark, stringResource(R.string.files_cut_off), stringResource(R.string.files_cut_off_text)) {
        Button(onSignIn, ButtonDefaults.shapes()) {
            Text(stringResource(R.string.files_cut_off_again))
        }
        TextButton(onEmpty, ButtonDefaults.shapes()) {
            Text(stringResource(R.string.files_cut_off_empty))
        }
    }
}

/** The reset does not get to its end. The tablet stays closed; a restart tries again. */
@Composable
fun StuckScreen(onRestart: () -> Unit, onAdmin: () -> Unit) {
    FullScreen(R.drawable.mark_dark, stringResource(R.string.stuck_title), stringResource(R.string.stuck_text)) {
        Button(onRestart, ButtonDefaults.shapes()) {
            Text(stringResource(R.string.management_reboot))
        }
        TextButton(onAdmin, ButtonDefaults.shapes()) {
            Text(stringResource(R.string.admin_title))
        }
    }
}
