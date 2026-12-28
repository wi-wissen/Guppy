package io.github.wi_wissen.goldfish.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.notices.Notice

/** How the app that sends is called and looks. */
class NoticeApp(val label: String, val icon: ImageBitmap?)

class NoticeActions(val open: (Notice) -> Unit = {}, val press: (Notice, Notice.Action) -> Unit = { _, _ -> }, val away: (Notice) -> Unit = {})

/** Above the apps for some seconds. Read out by TalkBack when it comes; a swipe to the side takes it away. */
@Composable
fun NoticeCard(notice: Notice, app: NoticeApp, actions: NoticeActions) {
    Away(notice, actions, stringResource(R.string.notice_hide), Modifier.padding(8.dp).widthIn(max = 480.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Content(notice, app, actions, raised = true)
    }
}

/** What has come in this session. A swipe to the side removes one. */
@Composable
fun NoticeList(notices: List<Notice>, app: (String) -> NoticeApp, actions: NoticeActions, modifier: Modifier = Modifier) {
    if (notices.isEmpty()) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        notices.forEach { notice ->
            key(notice.key) {
                val content = @Composable { Content(notice, app(notice.app), actions, raised = false) }
                if (notice.stays) content() else Away(notice, actions, stringResource(R.string.notice_remove), Modifier, content)
            }
        }
    }
}

@Composable
private fun Away(notice: Notice, actions: NoticeActions, name: String, modifier: Modifier, content: @Composable () -> Unit) {
    val swipe = rememberSwipeToDismissBoxState()
    LaunchedEffect(swipe.currentValue) {
        if (swipe.currentValue != SwipeToDismissBoxValue.Settled) actions.away(notice)
    }
    SwipeToDismissBox(
        swipe, {},
        modifier.semantics {
            customActions = listOf(CustomAccessibilityAction(name) { actions.away(notice); true })
        },
    ) { content() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Content(notice: Notice, app: NoticeApp, actions: NoticeActions, raised: Boolean) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(24.dp),
        shadowElevation = if (raised) 6.dp else 0.dp,
    ) {
        Column(
            Modifier.fillMaxWidth()
                .then(if (notice.opens) Modifier.clickable(role = Role.Button) { actions.open(notice) } else Modifier)
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = if (notice.actions.isEmpty()) 14.dp else 4.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (app.icon != null) Image(app.icon, null, Modifier.size(36.dp)) else Spacer(Modifier.size(36.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (notice.title.isNotEmpty()) Text(notice.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (notice.text.isNotEmpty()) Text(notice.text, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
            if (notice.actions.isNotEmpty()) {
                FlowRow(Modifier.fillMaxWidth().padding(start = 36.dp)) {
                    notice.actions.forEach { action -> TextButton({ actions.press(notice, action) }) { Text(action.name) } }
                }
            }
        }
    }
}
