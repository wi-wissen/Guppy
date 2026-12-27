package io.github.wi_wissen.goldfish

import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.wi_wissen.goldfish.classroom.Blocks
import io.github.wi_wissen.goldfish.classroom.ShowMode
import io.github.wi_wissen.goldfish.classroom.ShownPicture
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.files.Unsaved
import io.github.wi_wissen.goldfish.files.settled
import io.github.wi_wissen.goldfish.kiosk.ScreenRule
import io.github.wi_wissen.goldfish.kiosk.followScreenRule
import io.github.wi_wissen.goldfish.kiosk.isPinned
import io.github.wi_wissen.goldfish.notices.NoticeListener
import io.github.wi_wissen.goldfish.notices.Notices
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.setup.GuidedSwitch
import io.github.wi_wissen.goldfish.ui.BrokenScreen
import io.github.wi_wissen.goldfish.ui.CoverScreen
import io.github.wi_wissen.goldfish.ui.DesktopScreen
import io.github.wi_wissen.goldfish.ui.LockScreen
import io.github.wi_wissen.goldfish.ui.SetupNeededScreen
import io.github.wi_wissen.goldfish.ui.ShownScreen
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.StartScreen
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.StartTile
import io.github.wi_wissen.goldfish.ui.StuckScreen
import io.github.wi_wissen.goldfish.ui.SwitchesScreen
import io.github.wi_wissen.goldfish.ui.clockTime
import io.github.wi_wissen.goldfish.ui.hideSystemBars
import io.github.wi_wissen.goldfish.ui.longDate
import io.github.wi_wissen.goldfish.ui.showSystemBars
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** The home screen of the tablet: start screen, cover while resetting, or "not set up yet". */
open class HomeActivity : ComponentActivity() {
    /** True on a connected monitor. What belongs to the tablet as a whole stays with the tablet's own screen. */
    protected open val onMonitor = false

    private sealed interface Page {
        data object Blank : Page
        class SetupNeeded(val connected: Boolean) : Page
        data object Broken : Page

        /** The setup is not finished: a person still has to switch something on. */
        class Switches(val name: String, val missing: List<GuidedSwitch>) : Page
        class Start(val state: StartState) : Page
    }

    private val page = MutableStateFlow<Page>(Page.Blank)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        onBackPressedDispatcher.addCallback(this) { } // there is nothing behind the home screen
        if (isHome) followScreenRule()
        if (!onMonitor) lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch(Dispatchers.Default) { graph.settingsGuard.close() } // an admin may have opened them
                graph.stopWaitingForHelp()
                graph.switches.check()
                // The way back may be so short that the page has never stopped, for example from setting the screen lock.
                launch { if (graph.reset.status.value is ResetState.Idle && page.value is Page.Start) page.value = load() }
                // Somebody is back from the repair.
                graph.repair.compareAndSet(AppGraph.Repair.OPEN, AppGraph.Repair.NONE)
                combine(graph.reset.status, graph.repair) { status, repair -> Pair(status !is ResetState.Idle, repair) }
                    .collectLatest { (closed, repair) ->
                        graph.kiosk.setCovered(closed && repair == AppGraph.Repair.NONE)
                        if (repair == AppGraph.Repair.ASKED) openForRepair()
                    }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(graph.reset.status, graph.kiosk.screen, graph.updater.status, merge(graph.blocks.active, graph.files.session, graph.files.look, graph.server.teacherPass, graph.switches.missing), changes()) { reset, _, _, _, _ -> reset }
                    .collectLatest {
                        if (graph.state.finished && !isHome && !onMonitor) {
                            graph.showHome()
                            finishAndRemoveTask()
                        } else if (it is ResetState.Idle) {
                            page.value = load()
                        }
                    }
            }
        }
        if (!onMonitor) lifecycleScope.launch {
            // What was copied must not reach the next pupil. Only the app in front may empty this.
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                graph.newSession.collect { isNew ->
                    if (!isNew) return@collect
                    runCatching { getSystemService(ClipboardManager::class.java).clearPrimaryClip() }
                    // A new session begins as in Goldfish OS: with the sign-in, which can be skipped.
                    // A class that was locked meanwhile gets it after the lock.
                    // Nor before the setup is finished.
                    graph.switches.missing.first { it.isEmpty() }
                    var rule: ScreenRule
                    do {
                        rule = graph.kiosk.screen.first { !it.covered && !it.held }
                        delay(300) // lock task mode ends first
                    } while (graph.kiosk.screen.value != rule)
                    if (graph.files.services.isEmpty() || rule.pinned) {
                        graph.newSession.value = false
                    } else {
                        // The page itself says when somebody has seen it: shortly after the start Android may open
                        // the start screen once more, on top of it.
                        startActivity(Intent(this@HomeActivity, FilesActivity::class.java))
                    }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                graph.kiosk.screen.map { it.held }.distinctUntilChanged().collect { held ->
                    if (held) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        delay(300) // lock task mode ends first, otherwise Android refuses the app
                        if (!onMonitor) graph.returnToApp()
                    }
                }
            }
        }
        setContent {
            val reset by graph.reset.status.collectAsStateWithLifecycle()
            val current by page.collectAsStateWithLifecycle()
            val rule by graph.kiosk.screen.collectAsStateWithLifecycle()
            val unsaved by remember { graph.files.uploads.unsaved.settled() }.collectAsStateWithLifecycle(Unsaved())
            val lost by graph.files.uploads.lost.collectAsStateWithLifecycle()
            val covered = reset !is ResetState.Idle || rule.held
            LaunchedEffect(covered) { if (covered) hideSystemBars() else showSystemBars() }
            val pupil by graph.pupil.service.collectAsStateWithLifecycle()
            val teacher by (pupil?.shown ?: NOTHING).collectAsStateWithLifecycle()
            // The teacher's screen stands above the lock page.
            val picture = teacher?.takeIf { rule.showing && it.mode == ShowMode.FULLSCREEN }
            SchoolTheme {
                val shown = current
                when {
                    reset is ResetState.Running -> CoverScreen(reset as ResetState.Running, saving = unsaved.waiting > 0)
                    reset is ResetState.Stuck -> StuckScreen(graph.control::reboot, ::openAdmin)
                    picture != null -> ShownScreen(picture)
                    rule.held -> LockScreen()
                    shown is Page.SetupNeeded -> SetupNeededScreen(BuildConfig.VERSION_NAME, shown.connected)
                    shown is Page.Switches -> SwitchesScreen(shown.name, shown.missing, ::openSwitch, ::openAdmin)
                    shown is Page.Broken -> BrokenScreen(::openAdmin)
                    shown is Page.Start -> {
                        val desktop by graph.desktop.state.collectAsStateWithLifecycle()
                        val state = shown.state.copy(desktop = desktop.allowed, unsaved = unsaved, lost = lost)
                        if (onMonitor || desktop.active) DesktopScreen(state, actions) else StartScreen(state, actions)
                    }
                }
            }
        }
    }

    /** Opened by hand from the app list before the setup, it is an ordinary window and gives way afterwards. */
    private val isHome get() = intent.hasCategory(Intent.CATEGORY_HOME)

    override fun onStart() {
        super.onStart()
        graph.onUnlocked()
    }

    private val actions = StartActions(
        openApp = { if (graph.catalog.open(it, options())) tellAbout(it) else failed() },
        openPage = { if (!graph.catalog.openPage(it, options())) failed() },
        reset = { graph.reset.start() },
        admin = ::openAdmin,
        desktop = { graph.desktop.choose(it) },
        saveAgain = { graph.files.uploads.retry() },
        lostSeen = { graph.files.uploads.lostSeen() },
        classroom = { startActivity(Intent(this, TeacherActivity::class.java)) },
        files = { startActivity(Intent(this, FilesActivity::class.java)) },
        setLock = { startActivity(Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD)) },
    )

    /** A window of its own in the desktop mode, otherwise as always. */
    private fun options(): Bundle? {
        if (!onMonitor && !graph.desktop.state.value.active) return null
        val screen = getSystemService(DisplayManager::class.java).getDisplay(display?.displayId ?: Display.DEFAULT_DISPLAY) ?: return null
        return graph.desktop.options(screen)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        graph.desktop.refresh() // a keyboard was connected or removed
    }

    /** In the background LocalSend gets nothing, and says nothing about it (docs/LOCALSEND.md). */
    private fun tellAbout(app: String) {
        if (app == Blocks.LOCALSEND && graph.localSendTold.compareAndSet(false, true)) Toast.makeText(this, R.string.localsend_stay_open, Toast.LENGTH_LONG).show()
    }

    private fun failed() = Toast.makeText(this, R.string.start_app_failed, Toast.LENGTH_SHORT).show()

    private suspend fun openForRepair() {
        val free = withTimeoutOrNull(REPAIR_MS) {
            while (isPinned()) delay(100)
            true
        }
        graph.repair.value = if (free == true) AppGraph.Repair.OPEN else AppGraph.Repair.NONE
        openAdmin()
    }

    /** The service itself says when it runs, and that brings this page back, see [AppGraph.switches]. */
    private fun openSwitch(switch: GuidedSwitch) {
        graph.settingsGuard.open()
        startActivity(switch.open(this))
    }

    private fun openAdmin() = startActivity(Intent(this, AdminActivity::class.java))

    /** The minute, installed apps, and the first moment. */
    private fun changes() = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(Unit)
            }
        }
        val packages = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        val clock = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        registerReceiver(receiver, packages)
        registerReceiver(receiver, clock)
        send(Unit)
        awaitClose { unregisterReceiver(receiver) }
    }

    private suspend fun load(): Page = withContext(Dispatchers.IO) {
        if (!graph.state.finished) {
            return@withContext Page.SetupNeeded(connected = graph.control.isDeviceOwner && graph.setupStore.hasFiles())
        }
        val settings = graph.config.settings() ?: return@withContext Page.Broken
        val missing = graph.switches.check()
        if (missing.isNotEmpty()) return@withContext Page.Switches(settings.device.name, missing)
        val rule = graph.kiosk.screen.value
        val kiosk = rule.kiosk
        val apps = graph.catalog.startApps(
            first = kiosk?.toList() ?: settings.android.apps.map { it.packageName },
            only = kiosk != null,
        )
        val teacher = settings.device.role == DeviceRole.TEACHER
        Page.Start(
            StartState(
                deviceName = settings.device.name,
                teacher = teacher,
                time = clockTime(this@HomeActivity),
                date = longDate(),
                apps = apps.map { app -> StartTile(app.packageName, app.label, icon(app.packageName) { app.icon.toBitmap(ICON, ICON) }) },
                bookmarks = if (kiosk != null) emptyList() else settings.desktop?.bookmarks.orEmpty().map { StartTile(it.url, it.title, null) },
                kiosk = kiosk != null,
                kioskUntil = rule.kioskUntil?.let { clockTime(this@HomeActivity, inMs = it - android.os.SystemClock.elapsedRealtime()) },
                lockMissing = teacher && !graph.control.isScreenLockSet,
                helpMissing = !graph.control.isAccessibilityEnabled(),
                noticesMissing = Notices.allowedApps(settings).isNotEmpty() && !NoticeListener.isAccessGranted(this@HomeActivity),
                classroom = graph.teacher.isAvailable,
                files = graph.files.services.isNotEmpty(),
                user = graph.files.session.value?.user ?: graph.server.teacherPass.value?.user,
                pinned = if (kiosk != null) apps.size else settings.android.apps.size.coerceIn(3, 8),
                blocks = graph.blocks.active.value,
                wallpaper = graph.wallpaper()?.let(::wallpaper),
            ),
        )
    }

    private val icons = mutableMapOf<String, ImageBitmap>()

    private fun icon(name: String, draw: () -> android.graphics.Bitmap): ImageBitmap =
        icons.getOrPut(name) { draw().asImageBitmap() }

    private var picture: Pair<String, ImageBitmap?>? = null

    /** Decoded once and no larger than the screen needs. */
    private fun wallpaper(file: File): ImageBitmap? {
        val stamp = file.path + file.lastModified()
        picture?.let { if (it.first == stamp) return it.second }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val metrics = resources.displayMetrics
        val longest = maxOf(metrics.widthPixels, metrics.heightPixels)
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= longest) sample *= 2
        val result = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        picture = stamp to result
        return result
    }

    private companion object {
        const val ICON = 192
        const val REPAIR_MS = 10_000L
        val NOTHING = MutableStateFlow<ShownPicture?>(null)
    }
}
