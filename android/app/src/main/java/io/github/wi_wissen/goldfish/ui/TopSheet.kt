package io.github.wi_wissen.goldfish.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.bar.Side
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.notices.Notice

/**
 * Guppy's notifications and quick settings from the upper edge, one of them or both: on a tablet a card at each side, as
 * Android has them there, on a phone one below the other in a single card. [top]: what stays free above for the bar.
 */
@Composable
internal fun TopSheet(open: Boolean, sides: Set<Side>, state: StartState, actions: StartActions, close: () -> Unit, top: Dp, notices: @Composable () -> Unit) {
    val visible = remember { MutableTransitionState(false) }.apply { targetState = open }
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f)).pointerInput(Unit) { detectTapGestures { close() } })
    }
    val motion = MaterialTheme.motionScheme
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(top = top)) {
        AnimatedVisibility(visible, enter = slideInVertically(motion.defaultSpatialSpec()) { -it } + fadeIn(), exit = slideOutVertically(motion.fastSpatialSpec()) { -it } + fadeOut()) {
            if (isPhone()) {
                SheetCard(stringResource(if (sides.size > 1) R.string.panel_open else sides.first().title()), Modifier.padding(8.dp).fillMaxWidth()) {
                    if (Side.CONTROLS in sides) QuickSettings(state, actions, close)
                    if (Side.NOTICES in sides) notices()
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.spacedBy(8.dp)) {
                    // An empty place still takes no touches: beside a card one closes the sheet.
                    Box(Modifier.weight(1f)) { if (Side.NOTICES in sides) SheetCard(stringResource(Side.NOTICES.title()), Modifier.widthIn(max = CARD).fillMaxWidth()) { notices() } }
                    Box(Modifier.weight(1f), Alignment.TopEnd) { if (Side.CONTROLS in sides) SheetCard(stringResource(Side.CONTROLS.title()), Modifier.widthIn(max = CARD).fillMaxWidth()) { QuickSettings(state, actions, close) } }
                }
            }
        }
    }
}

private val CARD = 440.dp

internal fun Side.title() = if (this == Side.NOTICES) R.string.panel_notices else R.string.quick_title

@Composable
private fun SheetCard(title: String, modifier: Modifier, content: @Composable () -> Unit) = Surface(
    modifier.semantics { paneTitle = title }.pointerInput(Unit) { detectTapGestures { } },
    color = MaterialTheme.colorScheme.surfaceContainer,
    shape = RoundedCornerShape(32.dp),
) { Column(Modifier.verticalScroll(rememberScrollState())) { content() } }

/** [hasAccess]: Android tells Guppy about notifications. Otherwise the sheet says so, and only there. */
@Composable
internal fun NoticeSheet(notices: List<Notice>, app: (String) -> NoticeApp, actions: NoticeActions, removeAll: () -> Unit, hasAccess: Boolean = true) {
    if (notices.isEmpty()) {
        Text(
            stringResource(if (hasAccess) R.string.panel_no_notices else R.string.panel_no_access),
            Modifier.fillMaxWidth().padding(32.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
        return
    }
    Column(Modifier.padding(16.dp)) {
        NoticeList(notices, app, actions)
        if (notices.any { !it.stays }) TextButton(removeAll, Modifier.align(Alignment.End).padding(top = 8.dp)) { Text(stringResource(R.string.panel_remove_all)) }
    }
}

/**
 * What the teacher has set, and what that means. It cannot be put away, so it is no notification. Many of them would push
 * the controls out of sight, so then only their names stand there until somebody touches them.
 */
@Composable
internal fun BlockNotes(blocks: Set<Block>) {
    if (blocks.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    val short = blocks.size >= MANY && !open
    val touch = if (blocks.size < MANY) Modifier else {
        Modifier.clickable(onClickLabel = stringResource(if (open) R.string.panel_less else R.string.panel_more), role = Role.Button) { open = !open }
    }
    Surface(Modifier.fillMaxWidth().padding(bottom = 4.dp), color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(24.dp)) {
        Column(touch.padding(16.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(if (short) 4.dp else 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.panel_by_teacher), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                if (blocks.size >= MANY) Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, Modifier.size(20.dp))
            }
            blocks.sorted().forEach { block ->
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(block.icon()), null, Modifier.size(if (short) 18.dp else 22.dp))
                    Column {
                        // Without the internet no website opens, so the filter means nothing more.
                        val also = block == Block.WEBFILTER && Block.INTERNET in blocks
                        Text(stringResource(if (also) R.string.panel_webfilter_also else block.text()), style = if (short) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall)
                        if (!also && !short) Text(stringResource(block.meaning()), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

private const val MANY = 3

private fun Block.meaning(): Int = when (this) {
    Block.INTERNET -> R.string.panel_internet
    Block.WEBFILTER -> R.string.panel_webfilter
    Block.DRIVES -> R.string.panel_drives
    Block.LOCALSEND -> R.string.panel_localsend
    Block.STORAGE -> R.string.panel_storage
    Block.MEDIA -> R.string.panel_media
}
