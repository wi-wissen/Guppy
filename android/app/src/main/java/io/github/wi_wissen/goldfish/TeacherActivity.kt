package io.github.wi_wissen.goldfish

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.wi_wissen.goldfish.classroom.Classroom
import io.github.wi_wissen.goldfish.classroom.ClassroomEvent
import io.github.wi_wissen.goldfish.classroom.ClassroomState
import io.github.wi_wissen.goldfish.classroom.Connection
import io.github.wi_wissen.goldfish.classroom.Feature
import io.github.wi_wissen.goldfish.classroom.PictureState
import io.github.wi_wissen.goldfish.classroom.RemoteView
import io.github.wi_wissen.goldfish.classroom.Restriction
import io.github.wi_wissen.goldfish.classroom.RoomSwitch
import io.github.wi_wissen.goldfish.classroom.ShowMode
import io.github.wi_wissen.goldfish.classroom.ViewMode
import io.github.wi_wissen.goldfish.classroom.WebfilterSettings
import io.github.wi_wissen.goldfish.store.AdminAuth
import io.github.wi_wissen.goldfish.ui.ClassroomActions
import io.github.wi_wissen.goldfish.ui.ClassroomScreen
import io.github.wi_wissen.goldfish.ui.text
import io.github.wi_wissen.goldfish.ui.LargeView
import io.github.wi_wissen.goldfish.ui.LargeViewActions
import io.github.wi_wissen.goldfish.ui.LargeViewState
import io.github.wi_wissen.goldfish.ui.LoginMessage
import io.github.wi_wissen.goldfish.ui.TeacherSignInScreen
import io.github.wi_wissen.goldfish.ui.UnlockKeyScreen
import io.github.wi_wissen.goldfish.ui.rememberAction
import io.github.wi_wissen.goldfish.ui.PicturesCovered
import io.github.wi_wissen.goldfish.ui.ShowEndsProjectorDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Klassenraum": the room for somebody with a teacher's rights, for everybody else only the way to the sign-in. */
class TeacherActivity : ComponentActivity() {
    // Input goes out in order, and never on the main thread.
    private val one = Dispatchers.IO.limitedParallelism(1)
    private val sending = CoroutineScope(one)

    private var opened: Classroom? = null

    /** The projector that "Bildschirm zeigen" would end, and what to do if the teacher agrees. */
    private var endsProjector by mutableStateOf<Pair<String, () -> Unit>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val classroom = graph.teacher.open()
        if (classroom == null) {
            when {
                graph.kiosk.screen.value.pinned -> finishAndRemoveTask()
                graph.teacher.canSignIn -> askToSignIn()
                graph.teacher.isLocked -> askForKey()
                else -> finishAndRemoveTask()
            }
            return
        }
        opened = classroom
        // The pictures of pupils do not belong into the recent apps, least of all on a projector.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(false)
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
                TeacherSignInScreen(session?.user, { startActivity(FilesActivity.forClassroom(this)) }, { startActivity(Intent(this, AdminActivity::class.java)) }, ::finishAndRemoveTask)
            }
        }
        waitForTheRoom()
    }

    /** The school's key came locked from the school server. The admin password opens it, once. */
    private fun askForKey() {
        setContent {
            SchoolTheme {
                var checking by remember { mutableStateOf(false) }
                var message by remember { mutableStateOf<LoginMessage?>(null) }
                val run = rememberAction()
                LaunchedEffect(message) {
                    while (true) {
                        val left = graph.auth.remainingWait()
                        if (left == 0L) {
                            if (message is LoginMessage.Wait) message = null
                            break
                        }
                        message = LoginMessage.Wait("%d:%02d".format(left / 60, left % 60))
                        delay(1_000)
                    }
                }
                UnlockKeyScreen(checking, message, ::finishAndRemoveTask) { password ->
                    checking = true
                    message = null
                    run {
                        when (withContext(Dispatchers.Default) { graph.teacher.unlock(password) }) {
                            is AdminAuth.Result.Ok -> recreate()
                            AdminAuth.Result.Wrong -> message = LoginMessage.Wrong
                            is AdminAuth.Result.Wait -> message = LoginMessage.Wait("…")
                        }
                        checking = false
                    }
                }
            }
        }
        waitForTheRoom()
    }

    private fun waitForTheRoom() {
        lifecycleScope.launch {
            // Only certain apps, or the lock page: then there is no way in here either.
            launch { graph.kiosk.screen.first { it.pinned }; finishAndRemoveTask() }
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                graph.rights.teacher.first { it && graph.teacher.isAvailable }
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
        val icons by classroom.kioskIcons.collectAsStateWithLifecycle()
        val messages = remember { SnackbarHostState() }
        val second by graph.projector.secondDisplay.collectAsStateWithLifecycle()
        val seen = second || show.active // on a projector, or on the tablets of the class
        var uncovered by remember(seen) { mutableStateOf(false) } // forgotten as soon as nobody looks on, and with the page
        val covered = seen && !uncovered
        val resources = LocalResources.current
        val dark by graph.teacher.darkShowEnded.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED) // not behind the screen lock
        LaunchedEffect(dark) {
            if (!dark) return@LaunchedEffect
            messages.showSnackbar(resources.getString(R.string.show_ended_dark), duration = SnackbarDuration.Long)
            graph.teacher.darkShowEnded.value = false
        }
        LaunchedEffect(classroom) {
            classroom.events.collect { event ->
                val german = resources.configuration.locales[0].language == "de"
                messages.showSnackbar(
                    when (event) {
                        is ClassroomEvent.DeviceAdded -> resources.getString(R.string.event_new, event.name)
                        is ClassroomEvent.DeviceRestarted -> resources.getString(R.string.event_restarted, event.name)
                        is ClassroomEvent.SignRaised ->
                            resources.getString(R.string.event_sign, event.seat, if (german) event.sign.de else event.sign.en)
                        is ClassroomEvent.Reapplied ->
                            resources.getString(if (event.switches.isEmpty()) R.string.event_restricted else R.string.event_reapplied, event.name)
                        is ClassroomEvent.Incomplete -> resources.getString(R.string.event_incomplete, event.name, event.gaps.text(resources))
                        is ClassroomEvent.WebfilterEvaded -> resources.getString(R.string.event_evaded, event.name)
                    },
                )
            }
        }
        endsProjector?.let { (projector, show) ->
            ShowEndsProjectorDialog(projector, onShow = { endsProjector = null; show() }, onClose = { endsProjector = null })
        }
        Column(Modifier.fillMaxSize()) {
            if (covered) Box(Modifier.background(MaterialTheme.colorScheme.tertiaryContainer).statusBarsPadding()) { PicturesCovered { uncovered = true } }
            Box(if (covered) Modifier.weight(1f).consumeWindowInsets(WindowInsets.statusBars) else Modifier.weight(1f)) {
                Pages(classroom, state, show.active, covered, icons, messages)
            }
        }
    }

    /** The room, or one device in full. */
    @Composable
    private fun Pages(classroom: Classroom, state: ClassroomState, showing: Boolean, covered: Boolean, icons: Map<String, IntArray>, messages: SnackbarHostState) {
        var opened by rememberSaveable { mutableStateOf<String?>(null) }
        var mode by rememberSaveable { mutableStateOf(ViewMode.WATCH) }
        val name = opened
        val device = state.devices.find { it.name == name }
        if (name != null && device != null) {
            BackHandler { opened = null }
            DisposableEffect(Unit) {
                classroom.setOverviewVisible(false)
                onDispose { classroom.setOverviewVisible(true) }
            }
            val view = remember(name, mode) { classroom.openView(name, mode) }
            LaunchedEffect(view) {
                // The class has rested meanwhile: a closed view shows its last picture for ever.
                view.status.first { it == RemoteView.Status.CLOSED }
                opened = null
            }
            DisposableEffect(view) { onDispose { sending.launch { view.close() } } }
            val frame by view.frame.collectAsStateWithLifecycle()
            LargeView(
                LargeViewState(name, device.seat, mode, frame, device.locked, Feature.CONTROL in device.features, device.picture == PictureState.PRIVATE, covered),
                viewActions(classroom, view, close = { opened = null }, setMode = { mode = it }) { by ->
                    val others = state.devices.filter { it.connection == Connection.CONNECTED }.map { it.name }
                    if (others.isNotEmpty()) opened = others[Math.floorMod(others.indexOf(name) + by, others.size)]
                },
            )
        } else {
            ClassroomScreen(
                state,
                showing,
                roomActions(classroom, messages) { device, wanted ->
                    mode = wanted
                    opened = device
                },
                messages,
                covered,
                icons,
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
                val start: () -> Unit = {
                    lifecycleScope.launch {
                        if (!graph.teacher.show(mode, names)) messages.showSnackbar(getString(R.string.show_refused))
                    }
                }
                val projector = graph.projector.connected.value
                if (projector != null && !classroom.show.state.value.active && !graph.capture.isRunning) endsProjector = projector to start else start()
            }

            override fun stopShow() = classroom.show.stop()
            override fun clearSigns(names: Collection<String>?) = classroom.clearSigns(names)
            override fun reboot(names: Collection<String>?) = ask(names, Feature.REBOOT) { classroom.reboot(names) }
            override fun reset(names: Collection<String>?) = ask(names, Feature.RESET) { classroom.reset(names) }
            override fun update(names: Collection<String>?) = background { classroom.update(names) }
            override fun powerOff(names: Collection<String>?) = background { classroom.powerOff(names) }
            override fun wake(names: Collection<String>?) = background { classroom.wake(names) }
            override fun askKioskIcons(names: Collection<String>?) = classroom.askKioskIcons(names)

            override fun kiosk(names: Collection<String>?, wanted: Restriction, minutes: Int) {
                lifecycleScope.launch {
                    val asked = classroom.state.value.devices.filter {
                        (names == null || it.name in names) && it.connection == Connection.CONNECTED && Feature.KIOSK in it.features
                    }.map { it.name }
                    withContext(one) { classroom.kiosk(names, wanted, minutes) }
                    if (wanted.isEmpty) return@launch
                    delay(KIOSK_ANSWER_MS)
                    // A tablet that has nothing of it is not restricted, or nobody could use it.
                    val free = classroom.state.value.devices.filter { it.name in asked && it.connection == Connection.CONNECTED && it.kiosk.isEmpty }
                    if (free.isNotEmpty()) messages.showSnackbar(getString(R.string.kiosk_not, free.joinToString { it.name }))
                }
            }

            /** Nobody may believe that a sleeping tablet was restarted or emptied. */
            private fun ask(names: Collection<String>?, feature: Feature, action: () -> Unit) {
                val asleep = classroom.asleep(names, feature)
                background(action)
                if (asleep.isEmpty()) return
                lifecycleScope.launch { messages.showSnackbar(getString(R.string.not_reached_asleep, asleep.joinToString())) }
            }

            private fun background(action: () -> Unit) {
                sending.launch { action() }
            }
        }

    private companion object {
        const val KIOSK_ANSWER_MS = 4_000L
    }
}
