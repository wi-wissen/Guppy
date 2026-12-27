package io.github.wi_wissen.goldfish

import android.accessibilityservice.AccessibilityService
import android.app.ActivityOptions
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Rect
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.core.graphics.drawable.toDrawable
import io.github.wi_wissen.goldfish.classroom.Blocks
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.ShowMode
import io.github.wi_wissen.goldfish.classroom.ShownPicture
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.config.Style
import io.github.wi_wissen.goldfish.config.WebAddress
import io.github.wi_wissen.goldfish.controls.ControlsState
import io.github.wi_wissen.goldfish.files.Unsaved
import io.github.wi_wissen.goldfish.files.settled
import io.github.wi_wissen.goldfish.kiosk.ScreenRule
import io.github.wi_wissen.goldfish.kiosk.followScreenRule
import io.github.wi_wissen.goldfish.kiosk.isPinned
import io.github.wi_wissen.goldfish.look.AppIcon
import io.github.wi_wissen.goldfish.look.AppIcons
import io.github.wi_wissen.goldfish.notices.NoticeListener
import io.github.wi_wissen.goldfish.notices.Notices
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.setup.GuidedSwitch
import io.github.wi_wissen.goldfish.ui.BrokenScreen
import io.github.wi_wissen.goldfish.ui.CoverScreen
import io.github.wi_wissen.goldfish.ui.CutOffScreen
import io.github.wi_wissen.goldfish.ui.DesktopScreen
import io.github.wi_wissen.goldfish.ui.KeyboardWaker
import io.github.wi_wissen.goldfish.ui.LocalOrigin
import io.github.wi_wissen.goldfish.ui.LockScreen
import io.github.wi_wissen.goldfish.ui.ProjectorState
import io.github.wi_wissen.goldfish.ui.SettingsSection
import io.github.wi_wissen.goldfish.ui.SetupNeededScreen
import io.github.wi_wissen.goldfish.ui.ShownScreen
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.StartScreen
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.StartTile
import io.github.wi_wissen.goldfish.ui.StuckScreen
import io.github.wi_wissen.goldfish.ui.actions
import io.github.wi_wissen.goldfish.ui.SwitchesScreen
import io.github.wi_wissen.goldfish.ui.clockTime
import io.github.wi_wissen.goldfish.ui.hideSystemBars
import io.github.wi_wissen.goldfish.ui.longDate
import io.github.wi_wissen.goldfish.ui.showSystemBars
import io.github.wi_wissen.goldfish.webapp.SiteRules
import io.github.wi_wissen.goldfish.webapp.StartPages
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
                launch(Dispatchers.Default) { graph.look.onAndroidChanged() }
                launch(Dispatchers.Default) { graph.settingsGuard.close() } // an admin may have opened them
                graph.stopWaitingForHelp()
                graph.rights.refresh() // a screen lock may have been set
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
                combine(graph.reset.status, graph.kiosk.screen, graph.updater.status, merge(graph.blocks.active, graph.files.session, graph.rights.teacher, graph.projector.connected, graph.server.teacherPass, graph.switches.missing, graph.icons.version), changes()) { reset, _, _, _, _ -> reset }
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
        if (isHome && !onMonitor) lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                graph.kiosk.screen.map { rule -> rule.kiosk?.takeIf { !rule.held && !rule.covered } }.distinctUntilChanged().collectLatest { kiosk ->
                    if (kiosk == null) return@collectLatest
                    val open = withContext(Dispatchers.IO) { onlyThing(kiosk) } ?: return@collectLatest
                    while (!isPinned()) delay(100) // otherwise the app would run outside of the kiosk
                    delay(300) // this page itself was perhaps just called to the front
                    if (!graph.kiosk.opensByItself(kiosk)) return@collectLatest
                    open()
                    // Seen once on Android 16: the start got lost while the app from before was closing. This page ends
                    // the wait as soon as it is covered, so a crash of the app does not come here.
                    delay(OPENED_MS)
                    if (hasWindowFocus()) open()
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
            val cutOff by graph.files.cutOff.collectAsStateWithLifecycle()
            val covered = reset !is ResetState.Idle || rule.held
            val blocks by graph.blocks.active.collectAsStateWithLifecycle()
            // In a lesson with locked drives or chosen apps the person goes on, and the start screen says it.
            val asks = cutOff && !covered && current is Page.Start && rule.kiosk == null && Block.DRIVES !in blocks
            if (!onMonitor) LaunchedEffect(asks) { graph.kiosk.setAsking(asks) }
            LaunchedEffect(covered) { if (covered) hideSystemBars() else showSystemBars() }
            val pupil by graph.pupil.service.collectAsStateWithLifecycle()
            val teacher by (pupil?.shown ?: NOTHING).collectAsStateWithLifecycle()
            // The teacher's screen stands above the lock page.
            val picture = teacher?.takeIf { rule.showing && it.mode == ShowMode.FULLSCREEN }
            val shown = current
            if (shown !is Page.Start || covered || asks) {
                SchoolTheme {
                    // These pages are always dark.
                    SideEffect { darkSystemIcons(false) }
                    when {
                        reset is ResetState.Running -> {
                            val running = reset as ResetState.Running
                            val awake by graph.keyboardAwake.collectAsStateWithLifecycle()
                            if (awake || onMonitor) {
                                CoverScreen(running, saving = unsaved.waiting > 0)
                            } else {
                                KeyboardWaker(graph::onKeyboardWoken) { CoverScreen(running) }
                            }
                        }
                        reset is ResetState.Stuck -> StuckScreen(graph.control::reboot, ::openAdmin)
                        picture != null -> ShownScreen(picture)
                        rule.held -> LockScreen()
                        asks -> CutOffScreen(actions.files, actions.reset)
                        shown is Page.SetupNeeded -> SetupNeededScreen(BuildConfig.VERSION_NAME, shown.connected)
                        shown is Page.Switches -> SwitchesScreen(shown.name, shown.missing, ::openSwitch, ::openAdmin)
                        shown is Page.Broken -> BrokenScreen(::openAdmin)
                    }
                }
            } else {
                SchoolTheme {
                    val desktop by graph.desktop.state.collectAsStateWithLifecycle()
                    val look by graph.look.current.collectAsStateWithLifecycle()
                    val backdrop = backdrop(look)
                    val state = shown.state.copy(desktop = desktop.allowed, backdrop = backdrop, themedIcons = look.themedIcons, unsaved = unsaved, lost = lost, cutOff = cutOff)
                    // The clock of Android stands on the picture too.
                    backdrop?.let { SideEffect { darkSystemIcons(it.ink.black) } }
                    if (onMonitor || desktop.active) {
                        val controls by graph.controls.state.collectAsStateWithLifecycle(ControlsState())
                        DesktopScreen(state.copy(controls = controls), actions)
                    } else {
                        val home by homePressed.collectAsStateWithLifecycle()
                        val top by topTouched.collectAsStateWithLifecycle()
                        val own by graph.settingsGuard.isStatusBarClosed.collectAsStateWithLifecycle()
                        val controls by graph.controls.state.collectAsStateWithLifecycle(ControlsState())
                        if (own && !state.kiosk) TouchesAtTheTop()
                        CompositionLocalProvider(LocalOrigin provides { origin = Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) }) {
                            StartScreen(state.copy(controls = controls, ownQuickSettings = own), actions, home, top)
                        }
                    }
                }
            }
        }
    }

    /** Opened by hand from the app list before the setup, it is an ordinary window and gives way afterwards. */
    private val isHome get() = intent.hasCategory(Intent.CATEGORY_HOME)

    private val topTouched = MutableStateFlow(0)

    /** Only while this page is in front, and gone as soon as a dialog of Android has the focus. */
    @Composable
    private fun TouchesAtTheTop() {
        val service by GuppyAccessibilityService.instance.collectAsStateWithLifecycle()
        val height = WindowInsets.statusBars.getTop(LocalDensity.current)
        val focused = LocalWindowInfo.current.isWindowFocused
        LifecycleResumeEffect(service, height, focused) {
            if (focused) service?.topStrip?.show(height) { topTouched.value++ }
            onPauseOrDispose { service?.topStrip?.hide() }
        }
    }

    /** Closes what lies over the start screen, as in every launcher. */
    private val homePressed = MutableStateFlow(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        homePressed.value++
    }

    override fun onStart() {
        super.onStart()
        graph.onUnlocked()
    }

    private val actions by lazy { StartActions(
        openApp = { if (graph.catalog.open(it, options())) tellAbout(it) else failed() },
        openPage = { if (!openPage(it)) failed() },
        openShortcut = { if (!graph.shortcuts.open(it.packageName, it.id, origin, options())) failed() },
        projector = { graph.projector.open() },
        reset = { graph.reset.start() },
        admin = ::openAdmin,
        desktop = { graph.desktop.choose(it) },
        saveAgain = { graph.files.uploads.retry() },
        lostSeen = { graph.files.uploads.lostSeen() },
        classroom = { startActivity(Intent(this, TeacherActivity::class.java), options()) },
        files = { startActivity(Intent(this, FilesActivity::class.java), options()) },
        settings = { startActivity(Intent(this, SettingsActivity::class.java), options()) },
        openSettings = { section ->
            val page = if (section == SettingsSection.ADMIN) AdminActivity::class.java else SettingsActivity::class.java
            startActivity(Intent(this, page).putExtra(SettingsActivity.SECTION, section.name))
        },
        setLock = { startActivity(Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD)) },
        controls = graph.controls.actions(),
        dark = { on -> graph.look.change { it.with(if (on) Style.DARK else Style.LIGHT) } },
        signOut = { startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.SECTION, SettingsSection.ACCOUNT.name).putExtra(SettingsActivity.SIGN_OUT, true)) },
        androidShade = { GuppyAccessibilityService.instance.value?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) },
    ) }

    /** Opens the one app or website of a kiosk that has nothing else. Counted is what this tablet really has. */
    private fun onlyThing(kiosk: Set<String>): (() -> Unit)? {
        if (packageName in kiosk && graph.files.services.isNotEmpty()) return null // "Meine Dateien" is a second thing
        val apps = graph.catalog.startApps(kiosk.filterNot(StartPages::isAddress), only = true)
        val pages = graph.startPages()
        if (apps.size + pages.size != 1) return null
        return { apps.singleOrNull()?.let { graph.catalog.open(it.packageName, options()) } ?: openPage(pages.single().url) }
    }

    private fun openPage(url: String): Boolean {
        val page = graph.startPages().find { it.url == url } ?: return false
        if (page.inBrowser) return graph.catalog.openPage(url, options())
        startActivity(graph.windows.intent(page, dark = graph.look.current.value.isDark(), seed = graph.look.current.value.seed), options())
        return true
    }

    /** The icon that was touched last. */
    private var origin: Rect? = null

    /** A window of its own in the desktop mode. Otherwise the app grows out of its icon, as Launcher3 does it without rights of the system. */
    private fun options(): Bundle? {
        val from = origin.also { origin = null }
        if (!onMonitor && !graph.desktop.state.value.active) {
            return from?.let { ActivityOptions.makeClipRevealAnimation(window.decorView, it.left, it.top, it.width(), it.height()).toBundle() }
        }
        val screen = getSystemService(DisplayManager::class.java).getDisplay(display?.displayId ?: Display.DEFAULT_DISPLAY) ?: return null
        return graph.desktop.options(screen)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        graph.desktop.refresh() // a keyboard was connected or removed
        lifecycleScope.launch(Dispatchers.Default) { graph.look.onAndroidChanged() }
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
        val shortcuts = if (kiosk == null) graph.shortcuts.all() else emptyMap()
        val apps = graph.catalog.startApps(
            first = kiosk?.toList() ?: settings.android.apps.map { it.packageName },
            only = kiosk != null,
        )
        val teacher = settings.device.role == DeviceRole.TEACHER
        // The start page itself may be what a kiosk allows. It keeps its folders then.
        val home = settings.android.home?.takeIf { kiosk == null || kiosk == it.items.toSet() }
        val allApps = home?.allApps != false || teacher
        val named = home?.items?.mapTo(HashSet(), WebAddress::key).orEmpty()
        Page.Start(
            StartState(
                deviceName = settings.device.name,
                teacher = teacher,
                time = clockTime(this@HomeActivity),
                date = longDate(),
                apps = apps.filter { allApps || it.packageName in named }.map { app ->
                    val icon = icons.getOrPut(app.packageName) { maker.of(app.packageName, app.icon) }
                    StartTile(app.packageName, app.label, icon, shortcuts[app.packageName].orEmpty())
                },
                bookmarks = graph.startPages().filter { allApps || WebAddress.key(it.url) in named }.map { page ->
                    val icon = icons.getOrPut("${page.url} ${page.name} ${graph.icons.version.value}") {
                        maker.of(SiteRules.hostOf(page.url).orEmpty(), graph.icons.picture(page).toDrawable(resources))
                    }
                    StartTile(page.url, page.name, icon)
                },
                kiosk = kiosk != null,
                home = home,
                allApps = allApps,
                kioskUntil = rule.kioskUntil?.let { clockTime(this@HomeActivity, inMs = it - android.os.SystemClock.elapsedRealtime()) },
                lockMissing = teacher && !graph.control.isScreenLockSet,
                helpMissing = !graph.control.isAccessibilityEnabled(),
                noticesMissing = Notices.allowedApps(settings).isNotEmpty() && !NoticeListener.isAccessGranted(this@HomeActivity),
                classroom = graph.teacher.isAvailable,
                files = graph.files.services.isNotEmpty() && graph.kiosk.filesAllowed,
                user = graph.files.session.value?.user ?: graph.server.teacherPass.value?.user,
                pinned = if (kiosk != null) apps.size else settings.android.apps.size.coerceIn(3, 8),
                blocks = graph.blocks.active.value,
                settings = kiosk == null,
                canBeDark = graph.control.canSetNight,
                projector = graph.projector.connected.value.let { if (it != null || graph.projector.isAvailable) ProjectorState(it) else null },
                browser = graph.catalog.browsers().firstOrNull(),
                first = settings.android.apps.count { own -> apps.any { it.packageName == own.packageName } },
            ),
        )
    }

    private val maker by lazy { AppIcons(applicationContext) }
    private val icons = mutableMapOf<String, AppIcon>()

    private companion object {
        const val REPAIR_MS = 10_000L
        const val OPENED_MS = 2_500L
        val NOTHING = MutableStateFlow<ShownPicture?>(null)
    }
}
