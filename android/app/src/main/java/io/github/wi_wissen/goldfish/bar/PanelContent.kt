package io.github.wi_wissen.goldfish.bar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.classroom.PupilState
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.controls.ControlsState
import io.github.wi_wissen.goldfish.notices.NoticeListener
import io.github.wi_wissen.goldfish.ui.NoticeActions
import io.github.wi_wissen.goldfish.ui.NoticeApp
import io.github.wi_wissen.goldfish.ui.NoticeSheet
import io.github.wi_wissen.goldfish.ui.RaiseState
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.longDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

private val NO_CLASSROOM = MutableStateFlow<PupilState?>(null)

/** What the sheet above an app shows. The start screen has the same in its own state. */
@Composable
internal fun panelState(graph: AppGraph): StartState {
    val controls by graph.controls.state.collectAsState(ControlsState())
    val session by graph.files.session.collectAsState()
    val pass by graph.server.teacherPass.collectAsState()
    val blocks by graph.blocks.active.collectAsState()
    val rule by graph.kiosk.screen.collectAsState()
    val service by graph.pupil.service.collectAsState()
    val classroom by (service?.state ?: NO_CLASSROOM).collectAsState()
    val known by produceState(StartState(""), rule, session, pass) {
        value = withContext(Dispatchers.IO) {
            StartState(
                deviceName = graph.config.settings()?.device?.name.orEmpty(),
                teacher = graph.config.settings()?.device?.role == DeviceRole.TEACHER,
                files = graph.files.services.isNotEmpty() && graph.kiosk.filesAllowed,
                classroomSignIn = rule.kiosk == null && graph.teacher.asksFirst,
                date = longDate(),
            )
        }
    }
    return known.copy(
        user = session?.user ?: pass?.user, controls = controls, blocks = blocks, kiosk = rule.kiosk != null, settings = rule.kiosk == null,
        canBeDark = graph.control.canSetNight, raise = classroom?.let { RaiseState(it.connected, it.sign) },
    )
}

/** The notifications of the apps the school allows. [close]: what one opens, or the page its button leads to, is behind the sheet. */
@Composable
internal fun PanelNotices(graph: AppGraph, close: () -> Unit) {
    val context = LocalContext.current
    val notices by graph.notices.list.collectAsState()
    val listener by NoticeListener.instance.collectAsState()
    val names = remember { mutableStateMapOf<String, NoticeApp>() }
    LaunchedEffect(notices) {
        for (app in notices.map { it.app }.toSet() - names.keys) names[app] = withContext(Dispatchers.IO) { graph.catalog.noticeApp(app) }
    }
    NoticeSheet(
        notices, { names[it] ?: NoticeApp("", null) },
        NoticeActions({ graph.notices.open(it); close() }, { notice, action -> graph.notices.press(notice, action); close() }, graph.notices::dismiss),
        graph.notices::dismissAll,
        // The service itself may be away for a moment.
        hasAccess = listener != null || NoticeListener.isAccessGranted(context),
    )
}
