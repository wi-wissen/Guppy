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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import io.github.wi_wissen.goldfish.notices.Notice
import androidx.compose.material3.TextButton
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.capture.Side
import io.github.wi_wissen.goldfish.classroom.Block

/**
 * One of the two sheets from the upper edge, beside its edge on a tablet and as wide as the screen on a phone. It fills a
 * window of its own; [notices] shows the notifications of the apps the school allows.
 */
@Composable
internal fun TopSheet(open: Boolean, side: Side, state: StartState, actions: StartActions, close: () -> Unit, notices: @Composable () -> Unit = { NoNotices() }) {
    val visible = remember { MutableTransitionState(false) }.apply { targetState = open }
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f)).pointerInput(Unit) { detectTapGestures { close() } })
    }
    val motion = MaterialTheme.motionScheme
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = if (side == Side.NOTICES) Alignment.TopStart else Alignment.TopEnd) {
        AnimatedVisibility(visible, enter = slideInVertically(motion.defaultSpatialSpec()) { -it } + fadeIn(), exit = slideOutVertically(motion.fastSpatialSpec()) { -it } + fadeOut()) {
            val title = stringResource(if (side == Side.NOTICES) R.string.panel_notices else R.string.quick_title)
            Surface(
                Modifier.padding(8.dp).widthIn(max = 440.dp).fillMaxWidth().semantics { paneTitle = title }.pointerInput(Unit) { detectTapGestures { } },
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(32.dp),
            ) {
                if (side == Side.NOTICES) notices() else QuickSettings(state, actions, close) { BlockNotes(state.blocks) }
            }
        }
    }
}

@Composable
internal fun NoticeSheet(notices: List<Notice>, app: (String) -> NoticeApp, actions: NoticeActions, removeAll: () -> Unit) {
    if (notices.isEmpty()) return NoNotices()
    Column(Modifier.padding(16.dp)) {
        NoticeList(notices, app, actions, Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()))
        if (notices.any { !it.stays }) TextButton(removeAll, Modifier.align(Alignment.End).padding(top = 8.dp)) { Text(stringResource(R.string.panel_remove_all)) }
    }
}

@Composable
internal fun NoNotices() = Text(
    stringResource(R.string.panel_no_notices),
    Modifier.fillMaxWidth().padding(32.dp),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
    style = MaterialTheme.typography.bodyLarge,
)

/**
 * What the teacher has set, and what that means. It cannot be put away, so it is no notification. Many of them would push
 * the controls out of sight, so then only their names stand there until somebody touches them.
 */
@Composable
private fun BlockNotes(blocks: Set<Block>) {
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

/** Beside Android's clock, above every app. On a ground of its own, because nobody knows the colours below. */
@Composable
internal fun BarMarks(blocks: Set<Block>) = Row(
    Modifier.fillMaxSize().background(Brand.Navy, CircleShape).padding(horizontal = 6.dp),
    Arrangement.SpaceEvenly,
    Alignment.CenterVertically,
) {
    blocks.sorted().forEach { Icon(painterResource(it.icon()), stringResource(it.text()), Modifier.size(15.dp), tint = Color.White) }
}
