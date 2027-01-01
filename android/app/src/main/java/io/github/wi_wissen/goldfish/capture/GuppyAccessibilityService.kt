package io.github.wi_wissen.goldfish.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.admin.AdminNotice
import io.github.wi_wissen.goldfish.classroom.Frame
import io.github.wi_wissen.goldfish.files.FileApp
import io.github.wi_wissen.goldfish.graph
import io.github.wi_wissen.goldfish.kiosk.HomeGuard
import io.github.wi_wissen.goldfish.localsend.LocalSendNaming
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Remote control, single pictures of the screen, and windows Android hides nowhere, for the note "Fernansicht aktiv"
 * (see [io.github.wi_wissen.goldfish.classroom.Overlays]). It asks for no events but that windows open: Android's settings are closed for pupils, and in an exam the choice of pictures.
 */
class GuppyAccessibilityService : AccessibilityService() {
    val injector = InputInjector(this)
    private val settingsPackage by lazy { graph.catalog.settingsPackage() }
    private val notice = AdminNotice()

    /** Waits for the name of a dialog of the settings. */
    private var nameless: Job? = null
    private var quietUntil = 0L
    private val homeGuard by lazy { HomeGuard(this, graph) }
    private val localSend by lazy { LocalSendNaming(this, graph, scope) }
    private var guarding: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** A window has changed. */
    private val changes = Channel<Unit>(Channel.CONFLATED)

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            for (change in changes) if (graph.settingsGuard.isClosed) closePermissionPage()
        }
    }

    override fun onServiceConnected() {
        guarding = guarding ?: scope.launch {
            launch { homeGuard.run() }
            // A page that has come before the settings were closed, for example while this app started, says nothing any more.
            graph.settingsGuard.isLeading.collect { if (it) lookAgain() }
        }
        current.value = this
    }

    /**
     * Leads a pupil away from Android's settings. Android reports the windows of every app here; nothing but the name
     * of the app and of the page and, for the app for permissions, the title is looked at, and nothing is kept.
     */
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        homeGuard.onEvent(event)
        graph.overlays.panel.value?.windowsChanged()
        rememberPage(event)
        if (choosesPictures(event)) closePictures(event.packageName.toString())
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            cameForward(event.packageName?.toString())
            localSend.cameForward(event.packageName?.toString())
        }
        val guard = graph.settingsGuard
        if (!guard.isClosed) return
        if (guard.onePage && isWithin(event)) return
        val isSettings = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            (guard.leadsAway && event.packageName == settingsPackage || isSystemPage(event)) && !isNotice(event)
        if (!isSettings) {
            changes.trySend(Unit)
        } else if (graph.stuckApp.isStartingAnew || SystemClock.uptimeMillis() < quietUntil) { // the page reports itself several times while it closes
            lookAgain()
        } else {
            leadAway("the settings")
        }
    }

    /** While one page of the settings is open: true for that page. Any app that comes in front closes it. */
    private fun isWithin(event: AccessibilityEvent): Boolean {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return false
        val app = event.packageName?.toString() ?: return false
        if (app == settingsPackage) return graph.projectorPage.belongs(event.className?.toString().orEmpty())
        if (graph.catalog.isOffered(app)) graph.projectorPage.end()
        return false
    }

    /** In a kiosk: another app that offers its files, and without files Android's choice of pictures, where no suspension can stop it. */
    private fun choosesPictures(event: AccessibilityEvent): Boolean =
        event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && (
            event.packageName?.toString() in graph.fileGuard.strangers ||
                FileApp.isPictureChooser(event.className?.toString()) && graph.fileGuard.closes(graph.kiosk.screen.value)
            )

    private var closing: Job? = null

    /** Back, not to the start screen: it stands above the app of the exam and would be there again with it. */
    private fun closePictures(chooser: String) {
        if (closing?.isActive == true) return
        closing = scope.launch {
            Log.i("Guppy", "closed the choice of pictures")
            val text = if (graph.kiosk.filesAllowed) R.string.kiosk_not_listed else R.string.kiosk_no_files
            Toast.makeText(this@GuppyAccessibilityService, text, Toast.LENGTH_LONG).show()
            performGlobalAction(GLOBAL_ACTION_BACK)
            val gone = withTimeoutOrNull(CLOSING_MS) {
                while (true) {
                    delay(QUIET_MS)
                    when (appInFront()) {
                        chooser -> performGlobalAction(GLOBAL_ACTION_BACK)
                        null -> Unit // no answer: another "back" could end the app of the exam
                        else -> break
                    }
                }
                true
            }
            // Pictures must not stay in sight. The app of the exam goes on behind the start screen.
            if (gone == null) performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    /** On the tablet's own screen. Before Android 13 nobody says which screen it was. */
    val lastPages by lazy { LastPages(packageName, SystemClock::elapsedRealtime) }

    private fun rememberPage(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && event.displayId != Display.DEFAULT_DISPLAY) return
        lastPages.came(event.packageName?.toString() ?: return, event.className?.toString().orEmpty())
    }

    private var lastApp: String? = null
    private var unwanted: String? = null
    private var unwantedUntil = 0L

    /** This app is about to open a page nobody asked for. One that is in front already was opened by a person. */
    fun sendBack(app: String) {
        if (lastApp == app) return
        unwanted = app
        unwantedUntil = SystemClock.uptimeMillis() + UNWANTED_MS
    }

    private fun cameForward(app: String?) {
        lastApp = app
        if (app == null || app != unwanted || SystemClock.uptimeMillis() > unwantedUntil) return
        unwanted = null
        Log.i("Guppy", "closed a page an app opened by itself")
        scope.launch {
            // Back leads to the app before. A page may keep it for itself.
            performGlobalAction(GLOBAL_ACTION_BACK)
            delay(QUIET_MS)
            if (lastApp == app) performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    private suspend fun closePermissionPage() {
        // Without an answer the page may be there, and perhaps nothing changes any more.
        repeat(TRIES) {
            delay(maxOf(0, quietUntil - SystemClock.uptimeMillis()))
            when (Questions.ask { showsPermissionPage() }) {
                true -> leadAway("a page for permissions")
                false -> return
                null -> delay(QUIET_MS)
            }
        }
    }

    private var looking: Job? = null

    /**
     * Whether a page of the settings is in front that nobody has led away from: Android reports a page only when it comes. One
     * that comes while it is being led away, or while an app starts anew and throws it away, may be there afterwards all the same.
     */
    private fun lookAgain() {
        if (looking?.isActive == true) return
        looking = scope.launch {
            repeat(TRIES) {
                delay(LOOK_AGAIN_MS) // the start screen needs a moment
                while (graph.stuckApp.isStartingAnew) delay(QUIET_MS)
                val guard = graph.settingsGuard
                if (!guard.leadsAway || guard.onePage) return@launch
                when (appInFront()) {
                    settingsPackage -> leadAway("a page of the settings that was still there")
                    null -> Unit // no answer
                    else -> return@launch
                }
            }
        }
    }

    private fun leadAway(from: String) {
        quietUntil = SystemClock.uptimeMillis() + QUIET_MS
        Log.i("Guppy", "led away from $from")
        graph.projectorPage.end()
        performGlobalAction(GLOBAL_ACTION_HOME)
        graph.onLedAway()
        Toast.makeText(this, R.string.settings_closed, Toast.LENGTH_LONG).show()
    }

    private fun isNotice(event: AccessibilityEvent): Boolean {
        if (event.packageName != settingsPackage) return false
        nameless?.cancel()
        val page = notice.judge(event.className?.toString().orEmpty())
        if (page == AdminNotice.Page.DIALOG) {
            nameless = scope.launch {
                delay(AdminNotice.NAME_MS) // the name of the notice ends this
                if (appInFront() == settingsPackage) leadAway("a dialog of the settings")
            }
        }
        return page != AdminNotice.Page.SETTINGS
    }

    private fun isSystemPage(event: AccessibilityEvent): Boolean =
        graph.systemPages.isSetting(event.packageName?.toString() ?: return false, event.className?.toString().orEmpty())

    private fun showsPermissionPage(): Boolean {
        val all = windowsOnAllDisplays
        return (0 until all.size()).any { at ->
            all.valueAt(at).any { window ->
                window.type == AccessibilityWindowInfo.TYPE_APPLICATION && window.isActive &&
                    graph.permissionPages.isPage(window.title?.toString()) { window.root?.packageName?.toString() }
            }
        }
    }

    override fun onInterrupt() = Unit

    private val inUse = DisplayInUse { getSystemService(DisplayManager::class.java).getDisplay(it) != null }

    /** The display somebody is working on: the one with the window in use. Without an answer the one before. */
    suspend fun displayInUse(): Int = inUse.after(
        Questions.ask {
            val all = windowsOnAllDisplays
            (0 until all.size()).firstOrNull { at -> all.valueAt(at).any { it.isFocused } }?.let(all::keyAt) ?: Display.DEFAULT_DISPLAY
        },
    )

    /**
     * Connected monitors on which something else than this overlay is open, so they do not just repeat the tablet.
     * Null: Android does not tell.
     */
    suspend fun monitorsWithWindows(): Map<Int, Display>? {
        val monitors = getSystemService(DisplayManager::class.java).monitors()
        if (monitors.isEmpty()) return emptyMap()
        return Questions.ask {
            val all = windowsOnAllDisplays
            monitors.associateBy { it.displayId }
                .filterKeys { id -> all.get(id).orEmpty().any { it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY } }
        }
    }

    /** The package of the window in use, null if Android does not tell. Soon, because the lock page waits for it. */
    suspend fun appInFront(): String? = Questions.ask(SOON_MS) { rootInActiveWindow?.packageName?.toString() }

    override fun onDestroy() {
        current.compareAndSet(this, null)
        scope.cancel()
        injector.close()
        super.onDestroy()
    }

    /**
     * One picture of the screen, null if Android refuses. At most one a second. When a monitor is unplugged in this
     * moment, Android may never answer; a teacher would then see the monitor's last picture for good.
     */
    suspend fun takePicture(display: Int = Display.DEFAULT_DISPLAY): Frame? = handedOver(ANSWER_MS) { waiting ->
        takeScreenshot(
            display,
            { it.run() },
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    if (waiting.isEmpty) return screenshot.hardwareBuffer.close() // too late: nobody waits any more
                    waiting.give(
                        try {
                            screenshot.toFrame()
                        } catch (_: OutOfMemoryError) {
                            Log.w("Guppy", "picture skipped: no memory for it")
                            null
                        },
                    )
                }

                override fun onFailure(errorCode: Int) {
                    waiting.give(null)
                }
            },
        )
    }

    private fun ScreenshotResult.toFrame(): Frame? = hardwareBuffer.use { buffer ->
        val hardware = Bitmap.wrapHardwareBuffer(buffer, colorSpace)
        val bitmap = hardware?.copy(Bitmap.Config.ARGB_8888, false)
        hardware?.recycle()
        bitmap?.run {
            val pixels = IntArray(width * height)
            getPixels(pixels, 0, width, 0, 0, width, height)
            Frame(pixels, width, height).also { recycle() }
        }
    }

    companion object {
        private const val QUIET_MS = 400L
        private const val LOOK_AGAIN_MS = 1_000L
        private const val UNWANTED_MS = 5_000L
        private const val ANSWER_MS = 3_000L // a picture takes some tenths of a second
        private const val TRIES = 10

        /** For "back" to close the choice of pictures; on a slow tablet it does not always arrive. */
        private const val CLOSING_MS = 1_500L
        private const val SOON_MS = 500L
        private const val PATIENT_MS = 6_000L // longer than Android itself waits
        private val current = MutableStateFlow<GuppyAccessibilityService?>(null)

        /** Not null while Android has the service connected. */
        val instance: StateFlow<GuppyAccessibilityService?> = current.asStateFlow()
    }
}
