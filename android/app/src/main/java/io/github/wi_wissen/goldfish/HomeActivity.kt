package io.github.wi_wissen.goldfish

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.bar.PanelNotices
import io.github.wi_wissen.goldfish.classroom.Blocks
import io.github.wi_wissen.goldfish.classroom.ClassroomOverlay
import io.github.wi_wissen.goldfish.classroom.PupilState
import io.github.wi_wissen.goldfish.classroom.ShowMode
import io.github.wi_wissen.goldfish.classroom.ShownPicture
import io.github.wi_wissen.goldfish.config.Style
import io.github.wi_wissen.goldfish.controls.ControlsState
import io.github.wi_wissen.goldfish.files.Unsaved
import io.github.wi_wissen.goldfish.files.settled
import io.github.wi_wissen.goldfish.kiosk.ScreenRule
import io.github.wi_wissen.goldfish.kiosk.followScreenRule
import io.github.wi_wissen.goldfish.kiosk.isPinned
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.setup.GuidedSwitch
import io.github.wi_wissen.goldfish.accounts.Account
import io.github.wi_wissen.goldfish.ui.ChooseAccountScreen
import io.github.wi_wissen.goldfish.ui.BrokenScreen
import io.github.wi_wissen.goldfish.ui.CoverScreen
import io.github.wi_wissen.goldfish.ui.CutOffScreen
import io.github.wi_wissen.goldfish.ui.KeyboardWaker
import io.github.wi_wissen.goldfish.ui.LocalOrigin
import io.github.wi_wissen.goldfish.ui.LockScreen
import io.github.wi_wissen.goldfish.ui.RaiseState
import io.github.wi_wissen.goldfish.ui.SettingsSection
import io.github.wi_wissen.goldfish.ui.SetupNeededScreen
import io.github.wi_wissen.goldfish.ui.ShownScreen
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.StartScreen
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.StuckScreen
import io.github.wi_wissen.goldfish.ui.NamedScreen
import io.github.wi_wissen.goldfish.ui.NoUninvitedKeyboard
import io.github.wi_wissen.goldfish.ui.StationScreen
import io.github.wi_wissen.goldfish.ui.actions
import io.github.wi_wissen.goldfish.ui.hideStatusBar
import io.github.wi_wissen.goldfish.ui.hideSystemBars
import io.github.wi_wissen.goldfish.ui.showSystemBars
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
class HomeActivity : ComponentActivity() {
    private sealed interface Page {
        data object Blank : Page
        class SetupNeeded(val connected: Boolean) : Page
        data object Broken : Page

        /** Waits for the cable. */
        class Station(val name: String?, val open: Boolean) : Page

        /** Set up, and nobody has seen yet how it is called. */
        class Named(val name: String, val missing: List<GuidedSwitch>) : Page
        class Start(val state: StartState) : Page
    }

    private val page = MutableStateFlow<Page>(Page.Blank)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val manager = getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            val at = android.view.inputmethod.InputMethodManager::class.java.getDeclaredField("mService").apply { isAccessible = true }
            val real = at.get(manager)!!
            if (!java.lang.reflect.Proxy.isProxyClass(real.javaClass)) {
                at.set(manager, java.lang.reflect.Proxy.newProxyInstance(real.javaClass.classLoader, arrayOf(Class.forName("com.android.internal.view.IInputMethodManager"))) { _, method, args ->
                    if (method.name == "showSoftInput" || method.name == "hideSoftInput") {
                        android.util.Log.i("Guppy", "waker call ${method.name} from " + Throwable().stackTrace.drop(3).take(16).joinToString(" < ") { it.className.substringAfterLast('.') + "." + it.methodName + ":" + it.lineNumber })
                    }
                    method.invoke(real, *(args ?: arrayOf()))
                })
            }
            android.util.Log.i("Guppy", "waker watches")
        } catch (e: Throwable) { android.util.Log.w("Guppy", "waker cannot watch: $e") }
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        onBackPressedDispatcher.addCallback(this) { } // there is nothing behind the home screen
        if (isHome) followScreenRule()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch(Dispatchers.Default) { graph.look.onAndroidChanged() }
                launch(Dispatchers.Default) { graph.closeSettings() }
                graph.onStartScreen()
                graph.stopWaitingForHelp()
                graph.rights.refresh() // a screen lock may have been set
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
                combine(graph.reset.status, graph.kiosk.screen, graph.updater.status, merge(graph.blocks.active, graph.files.session, graph.rights.teacher, graph.projector.connected, graph.server.teacherPass, graph.nameToShow, graph.station.isOpen, graph.station.name, graph.icons.version, graph.ownAccount.name, graph.accounts.list, graph.largeUpdater.status), changes()) { reset, _, _, _, _ -> reset }
                    .collectLatest {
                        if (graph.state.finished && !isHome) {
                            graph.showHome()
                            finishAndRemoveTask()
                        } else if (it is ResetState.Idle) {
                            page.value = load()
                        }
                    }
            }
        }
        lifecycleScope.launch {
            // What was copied must not reach the next pupil. Only the app in front may empty this.
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                graph.newSession.collect { isNew ->
                    if (!isNew) return@collect
                    runCatching { getSystemService(ClipboardManager::class.java).clearPrimaryClip() }
                    // A new session begins as in Goldfish OS: with the sign-in, which can be skipped.
                    // A class that was locked meanwhile gets it after the lock.
                    // Nor above the name of the tablet.
                    graph.nameToShow.first { !it }
                    graph.accounts.choosing.first { !it }
                    var rule: ScreenRule
                    do {
                        rule = graph.kiosk.screen.first { !it.covered && !it.held }
                        delay(300) // lock task mode ends first
                    } while (graph.kiosk.screen.value != rule)
                    // Shortly after a start only a touch ends the offer. Whoever has signed in without one is not asked again:
                    // the sign-in would come over whatever they have opened meanwhile.
                    val isSignedIn = graph.files.session.value != null || graph.server.teacherPass.value != null
                    if (graph.files.services.isEmpty() || rule.pinned || isSignedIn) {
                        graph.newSession.value = false
                    } else {
                        // The page itself says when somebody has seen it: shortly after the start Android may open
                        // the start screen once more, on top of it.
                        startActivity(Intent(this@HomeActivity, FilesActivity::class.java))
                    }
                }
            }
        }
        if (isHome) lifecycleScope.launch {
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
                        graph.returnToApp()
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
            val awake by graph.keyboardAwake.collectAsStateWithLifecycle()
            if (awake) NoUninvitedKeyboard()
            val choosing by graph.accounts.choosing.collectAsStateWithLifecycle()
            val blocks by graph.blocks.active.collectAsStateWithLifecycle()
            // In a lesson with locked drives or chosen apps the person goes on, and the start screen says it.
            val asks = cutOff && !covered && current is Page.Start && rule.kiosk == null && Block.DRIVES !in blocks
            LaunchedEffect(asks) { graph.kiosk.setAsking(asks) }
            // Like the sign-in of Goldfish OS. An exam or a kiosk has its apps and nothing else.
            val chooses = choosing && !covered && !asks && current is Page.Start && rule.kiosk == null
            val isBarClosed by graph.androidBar.isClosed.collectAsStateWithLifecycle()
            // Nowhere else would the whole bar be missing: these pages have none of their own.
            val hasBar = isBarClosed && !covered && !asks && !chooses && current is Page.Start
            LaunchedEffect(covered, hasBar) { if (covered) hideSystemBars() else if (hasBar) hideStatusBar() else showSystemBars() }
            LifecycleResumeEffect(hasBar) {
                graph.startBar.value = hasBar
                onPauseOrDispose { graph.startBar.value = false }
            }
            val pupil by graph.pupil.service.collectAsStateWithLifecycle()
            val teacher by (pupil?.shown ?: NOTHING).collectAsStateWithLifecycle()
            // The teacher's screen stands above the lock page.
            val picture = teacher?.takeIf { rule.showing && it.mode == ShowMode.FULLSCREEN }
            val shown = current
            if (chooses) {
                val accounts by graph.accounts.list.collectAsStateWithLifecycle()
                val opens by opening.collectAsStateWithLifecycle()
                SchoolTheme {
                    SideEffect { darkSystemIcons(false) }
                    ChooseAccountScreen(accounts.map { it.name }, graph.accounts::chooseShared, { enter(accounts[it]) }, ::openAdmin, accounts.indexOf(opens).takeIf { it >= 0 })
                }
            } else if (shown !is Page.Start || covered || asks) {
                SchoolTheme {
                    // These pages are always dark.
                    SideEffect { darkSystemIcons(false) }
                    when {
                        reset is ResetState.Running -> {
                            val running = reset as ResetState.Running
                            if (awake) {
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
                        shown is Page.Station -> StationScreen(shown.name, shown.open, BuildConfig.VERSION_NAME, graph.station::open)
                        shown is Page.Named -> NamedScreen(shown.name, shown.missing, graph::nameSeen, ::openAdmin)
                        shown is Page.Broken -> BrokenScreen(::openAdmin)
                    }
                }
            } else {
                SchoolTheme {
                    val look by graph.look.current.collectAsStateWithLifecycle()
                    val backdrop = backdrop(look)
                    val state = shown.state.copy(backdrop = backdrop, themedIcons = look.themedIcons, unsaved = unsaved, lost = lost, cutOff = cutOff)
                    // The clock of Android stands on the picture too.
                    backdrop?.let { SideEffect { darkSystemIcons(it.ink.black) } }
                    val classroom by (pupil?.state ?: NO_CLASSROOM).collectAsStateWithLifecycle()
                    val home by homePressed.collectAsStateWithLifecycle()
                    CompositionLocalProvider(LocalOrigin provides { origin = Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) }) {
                        val raise = classroom?.let { RaiseState(it.connected, it.sign) }
                        val controls by graph.controls.state.collectAsStateWithLifecycle(ControlsState())
                        val recording by graph.capture.recording.collectAsStateWithLifecycle()
                        val notices by graph.notices.list.collectAsStateWithLifecycle()
                        val panel by graph.startPanel.collectAsStateWithLifecycle()
                        val asked = remember { panel } // what was wanted before this page was there is over
                        StartScreen(
                            state.copy(raise = raise, bar = hasBar, controls = controls, watched = ClassroomOverlay.showsNote(classroom, recording), hasNotices = notices.isNotEmpty()),
                            actions, home, panelAsked = panel - asked,
                        ) { close -> PanelNotices(graph, close) }
                    }
                }
            }
        }
    }

    /** Opened by hand from the app list before the setup, it is an ordinary window and gives way afterwards. */
    private val isHome get() = intent.hasCategory(Intent.CATEGORY_HOME)

    /** Closes what lies over the start screen, as in every launcher. */
    private val homePressed = MutableStateFlow(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        homePressed.value++
    }

    override fun onStart() {
        super.onStart()
        graph.onUnlocked()
        graph.station.appear()
    }

    private val actions by lazy { StartActions(
        openApp = { if (graph.catalog.open(it, options())) tellAbout(it) else failed() },
        openPage = { if (!openPage(it)) failed() },
        openShortcut = {
            graph.stuckApp.onOpened(it.packageName)
            if (!graph.shortcuts.open(it.packageName, it.id, origin, options())) failed()
        },
        projector = { graph.projector.open() },
        raise = { graph.pupil.service.value?.setSign(it) },
        reset = { graph.reset.start() },
        admin = ::openAdmin,
        saveAgain = { graph.files.uploads.retry() },
        lostSeen = { graph.files.uploads.lostSeen() },
        classroom = { startActivity(Intent(this, TeacherActivity::class.java), options()) },
        files = { startActivity(Intent(this, FilesActivity::class.java), options()) },
        settings = { startActivity(Intent(this, SettingsActivity::class.java), options()) },
        openSettings = { section ->
            val page = if (section == SettingsSection.ADMIN) AdminActivity::class.java else SettingsActivity::class.java
            startActivity(Intent(this, page).putExtra(SettingsActivity.SECTION, section.name))
        },
        controls = graph.controls.actions(),
        dark = { on -> graph.look.change { it.with(if (on) Style.DARK else Style.LIGHT) } },
        setLock = { startActivity(Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD)) },
        signOut = { if (graph.ownAccount.isHere) graph.leaveAccount() else startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.SECTION, SettingsSection.ACCOUNT.name).putExtra(SettingsActivity.SIGN_OUT, true)) },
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

    /** The app grows out of its icon, as Launcher3 does it without rights of the system. */
    private fun options(): Bundle? {
        val from = origin.also { origin = null } ?: return null
        return ActivityOptions.makeClipRevealAnimation(window.decorView, from.left, from.top, from.width(), from.height()).toBundle()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) graph.firstReset.touched()
        return super.dispatchTouchEvent(event)
    }

    @SuppressLint("RestrictedApi") // as in FilesActivity
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) graph.firstReset.touched()
        return super.dispatchKeyEvent(event)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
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

    private val opening = MutableStateFlow<Account?>(null)

    private fun enter(account: Account) {
        if (!opening.compareAndSet(null, account)) return
        // In the scope of the app: this page goes to the background in the middle of it.
        graph.scope.launch {
            val done = try {
                graph.enter(account)
            } finally {
                opening.value = null
            }
            if (!done) withContext(Dispatchers.Main) { Toast.makeText(this@HomeActivity, R.string.accounts_not_open, Toast.LENGTH_LONG).show() }
        }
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
        if (graph.ownAccount.isHere && !graph.state.finished) return@withContext Page.Blank // the shared account has not answered yet
        if (!graph.state.finished) {
            if (graph.station.isWaiting) return@withContext Page.Station(graph.station.name.value, graph.station.isOpen.value)
            return@withContext Page.SetupNeeded(connected = graph.control.isDeviceOwner && graph.setupStore.hasFiles())
        }
        val settings = graph.config.settings() ?: return@withContext Page.Broken
        if (graph.nameToShow.value) return@withContext Page.Named(settings.device.name, graph.missingSwitches())
        Page.Start(tiles.state(settings))
    }

    private val tiles by lazy { StartTiles(this) }

    private companion object {
        const val REPAIR_MS = 10_000L
        const val OPENED_MS = 2_500L
        val NOTHING = MutableStateFlow<ShownPicture?>(null)
        val NO_CLASSROOM = MutableStateFlow<PupilState?>(null)
    }
}
