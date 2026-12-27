package io.github.wi_wissen.goldfish

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.wi_wissen.goldfish.classroom.Classroom
import io.github.wi_wissen.goldfish.classroom.ClassroomEvent
import io.github.wi_wissen.goldfish.classroom.Connection
import io.github.wi_wissen.goldfish.classroom.Feature
import io.github.wi_wissen.goldfish.classroom.PictureState
import io.github.wi_wissen.goldfish.classroom.RemoteView
import io.github.wi_wissen.goldfish.classroom.RoomSwitch
import io.github.wi_wissen.goldfish.classroom.ShowMode
import io.github.wi_wissen.goldfish.classroom.ViewMode
import io.github.wi_wissen.goldfish.classroom.WebfilterSettings
import io.github.wi_wissen.goldfish.ui.ClassroomActions
import io.github.wi_wissen.goldfish.ui.ClassroomScreen
import io.github.wi_wissen.goldfish.ui.LargeView
import io.github.wi_wissen.goldfish.ui.LargeViewActions
import io.github.wi_wissen.goldfish.ui.LargeViewState
import io.github.wi_wissen.goldfish.ui.TeacherSignInScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** "Klassenraum": the room for somebody with a teacher's rights, for everybody else only the way to the sign-in. */
class TeacherActivity : ComponentActivity() {
    // Input goes out in order, and never on the main thread.
    private val sending = CoroutineScope(Dispatchers.IO.limitedParallelism(1))

    private var opened: Classroom? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val classroom = graph.teacher.open()
        if (classroom == null) {
            if (graph.teacher.canSignIn && !graph.kiosk.screen.value.pinned) askToSignIn() else finishAndRemoveTask()
            return
        }
        opened = classroom
        lifecycleScope.launch {
            // Signed out, reset or midnight: nobody may find the room and its pictures in the recent apps.
            graph.teacher.classroom.first { it !== classroom }
            finishAndRemoveTask()
        }
        setContent { SchoolTheme { Content(classroom) } }
    }

    /** Nothing of the room is on this page, and no connection is made for it. */
    private fun askToSignIn() {
        setContent {
            SchoolTheme {
                val session by graph.files.session.collectAsStateWithLifecycle()
                TeacherSignInScreen(session?.user, { startActivity(FilesActivity.forClassroom(this)) }, ::finishAndRemoveTask)
            }
        }
        lifecycleScope.launch {
            // Only certain apps, or the lock page: then there is no way in here either.
            launch { graph.kiosk.screen.first { it.pinned }; finishAndRemoveTask() }
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                graph.server.teacherPass.first { it != null && graph.teacher.isAvailable }
                recreate()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        graph.teacher.classroom.value?.setOverviewVisible(true)
    }

    override fun onStop() {
        super.onStop()
        graph.teacher.classroom.value?.setOverviewVisible(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) opened?.let(graph.teacher::close)
    }

    @Composable
    private fun Content(classroom: Classroom) {
        val state by classroom.state.collectAsStateWithLifecycle()
        val show by classroom.show.state.collectAsStateWithLifecycle()
        var opened by rememberSaveable { mutableStateOf<String?>(null) }
        var mode by rememberSaveable { mutableStateOf(ViewMode.WATCH) }
        val messages = remember { SnackbarHostState() }
        val resources = LocalResources.current
        LaunchedEffect(classroom) {
            classroom.events.collect { event ->
                val german = resources.configuration.locales[0].language == "de"
                messages.showSnackbar(
                    when (event) {
                        is ClassroomEvent.DeviceAdded -> resources.getString(R.string.event_new, event.name)
                        is ClassroomEvent.DeviceRestarted -> resources.getString(R.string.event_restarted, event.name)
                        is ClassroomEvent.SignRaised ->
                            resources.getString(R.string.event_sign, event.seat, if (german) event.sign.de else event.sign.en)
                        is ClassroomEvent.Reapplied -> resources.getString(R.string.event_reapplied, event.name)
                        is ClassroomEvent.WebfilterEvaded -> resources.getString(R.string.event_evaded, event.name)
                    },
                )
            }
        }
        val name = opened
        val device = state.devices.find { it.name == name }
        if (name != null && device != null) {
            BackHandler { opened = null }
            DisposableEffect(Unit) {
                classroom.setOverviewVisible(false)
                onDispose { classroom.setOverviewVisible(true) }
            }
            val view = remember(name, mode) { classroom.openView(name, mode) }
            DisposableEffect(view) { onDispose { sending.launch { view.close() } } }
            val frame by view.frame.collectAsStateWithLifecycle()
            LargeView(
                LargeViewState(name, device.seat, mode, frame, device.locked, Feature.CONTROL in device.features, device.picture == PictureState.PRIVATE),
                viewActions(classroom, view, close = { opened = null }, setMode = { mode = it }) { by ->
                    val others = state.devices.filter { it.connection == Connection.CONNECTED }.map { it.name }
                    if (others.isNotEmpty()) opened = others[Math.floorMod(others.indexOf(name) + by, others.size)]
                },
            )
        } else {
            ClassroomScreen(
                state,
                show.active,
                roomActions(classroom, messages) { device, wanted ->
                    mode = wanted
                    opened = device
                },
                messages,
            )
        }
    }

    private fun viewActions(
        classroom: Classroom,
        view: RemoteView,
        close: () -> Unit,
        setMode: (ViewMode) -> Unit,
        step: (Int) -> Unit,
    ) = object : LargeViewActions {
        override fun close() = close()
        override fun setMode(mode: ViewMode) = setMode(mode)
        override fun setLocked(locked: Boolean) = classroom.setDevice(view.name, RoomSwitch.Lock, locked)
        override fun step(by: Int) = step(by)
        override fun pointer(x: Int, y: Int, buttons: Set<RemoteView.Button>) = send { view.pointer(x, y, buttons) }
        override fun scroll(x: Int, y: Int, dx: Int, dy: Int) = send { view.scroll(x, y, dx, dy) }
        override fun text(text: String) = send { view.text(text) }
        override fun key(keysym: Int, down: Boolean) = send { view.key(keysym, down) }

        private fun send(action: () -> Unit) {
            sending.launch { action() }
        }
    }

    private fun roomActions(classroom: Classroom, messages: SnackbarHostState, open: (String, ViewMode) -> Unit) =
        object : ClassroomActions {
            override fun close() = finish()
            override fun selectRoom(room: String) = classroom.selectRoom(room)
            override fun setRoom(switch: RoomSwitch, on: Boolean) = classroom.setRoom(switch, on)
            override fun setDevice(name: String, switch: RoomSwitch, on: Boolean) = classroom.setDevice(name, switch, on)
            override fun setWebfilter(settings: WebfilterSettings) = classroom.setWebfilter(settings)
            override fun open(name: String, mode: ViewMode) = open(name, mode)

            override fun show(mode: ShowMode, names: Collection<String>?) {
                lifecycleScope.launch {
                    if (!graph.teacher.show(mode, names)) messages.showSnackbar(getString(R.string.show_refused))
                }
            }

            override fun stopShow() = classroom.show.stop()
            override fun clearSigns(names: Collection<String>?) = classroom.clearSigns(names)
            override fun reboot(names: Collection<String>?) = background { classroom.reboot(names) }
            override fun reset(names: Collection<String>?) = background { classroom.reset(names) }
            override fun powerOff(names: Collection<String>?) = background { classroom.powerOff(names) }
            override fun wake(names: Collection<String>?) = background { classroom.wake(names) }
            override fun kiosk(names: Collection<String>?, packages: List<String>) =
                background { classroom.kiosk(names, packages, KIOSK_MINUTES) }

            private fun background(action: () -> Unit) {
                sending.launch { action() }
            }
        }

    private companion object {
        const val KIOSK_MINUTES = 60
    }
}
