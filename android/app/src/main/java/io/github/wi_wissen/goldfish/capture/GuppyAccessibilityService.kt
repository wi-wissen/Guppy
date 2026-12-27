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
import io.github.wi_wissen.goldfish.classroom.ClassroomOverlay
import io.github.wi_wissen.goldfish.classroom.Frame
import io.github.wi_wissen.goldfish.desktop.monitors
import io.github.wi_wissen.goldfish.graph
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
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.ConcurrentHashMap

/**
 * Remote control, single pictures of the screen, and the note "Fernansicht aktiv" above every app. It asks for
 * no events but the opening of Android's settings, which are closed for pupils.
 */
class GuppyAccessibilityService : AccessibilityService() {
    val injector = InputInjector(this)
    private var overlay: ClassroomOverlay? = null
    private val settingsPackage by lazy { graph.catalog.settingsPackage() }
    private val notice = AdminNotice()

    /** Waits for the name of a dialog of the settings. */
    private var nameless: Job? = null
    private var quietUntil = 0L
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
        overlay = overlay ?: ClassroomOverlay(this, graph)
        current.value = this
    }

    /**
     * Leads a pupil away from Android's settings. Android reports the windows of every app here; nothing but the name
     * of the app and of the page and, for the app for permissions, the title is looked at, and nothing is kept.
     */
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        rememberApp(event)
        val guard = graph.settingsGuard
        if (!guard.isClosed) return
        val isSettings = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            (guard.leadsAway && event.packageName == settingsPackage || isSystemPage(event)) && !isNotice(event)
        if (!isSettings) {
            changes.trySend(Unit)
        } else if (SystemClock.uptimeMillis() >= quietUntil) { // the page reports itself several times while it closes
            leadAway("the settings")
        }
    }

    /** The app whose page came last on each display. In memory only, and nothing but its name. */
    private val newest = ConcurrentHashMap<Int, String>()

    private fun rememberApp(event: AccessibilityEvent) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        newest[event.displayId] = event.packageName?.toString() ?: return
    }

    /**
     * An app from the start screen came last there. Known at once and without a question. Android's own windows do not
     * count: behind them there may be nothing, and then the monitor would stay empty.
     */
    fun showedApp(display: Int): Boolean = newest[display]?.let(graph.catalog::isOffered) == true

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

    private fun leadAway(from: String) {
        quietUntil = SystemClock.uptimeMillis() + QUIET_MS
        Log.i("Guppy", "led away from $from")
        performGlobalAction(GLOBAL_ACTION_HOME)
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

    @Volatile
    private var lastInUse = Display.DEFAULT_DISPLAY

    /** The display somebody is working on: the one with the window in use. Without an answer the one before. */
    suspend fun displayInUse(): Int = Questions.ask {
        val all = windowsOnAllDisplays
        (0 until all.size()).firstOrNull { at -> all.valueAt(at).any { it.isFocused } }?.let(all::keyAt) ?: Display.DEFAULT_DISPLAY
    }?.also { lastInUse = it } ?: lastInUse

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

    /**
     * An app somebody has opened there: not this one, and not a start screen Android puts on every monitor. Null:
     * Android does not tell.
     */
    suspend fun isAppOpenOn(display: Int): Boolean? = Questions.ask(PATIENT_MS) {
        val own = graph.catalog.homeScreens() + packageName
        windowsOnAllDisplays.get(display).orEmpty().any { window ->
            window.type == AccessibilityWindowInfo.TYPE_APPLICATION && window.root?.packageName?.toString().let { it != null && it !in own }
        }
    }

    /** The package of the window in use, null if Android does not tell. Soon, because the lock page waits for it. */
    suspend fun appInFront(): String? = Questions.ask(SOON_MS) { rootInActiveWindow?.packageName?.toString() }

    override fun onDestroy() {
        current.compareAndSet(this, null)
        overlay?.close()
        overlay = null
        scope.cancel()
        injector.close()
        super.onDestroy()
    }

    /** One picture of the screen, null if Android refuses. At most one a second. */
    suspend fun takePicture(display: Int = Display.DEFAULT_DISPLAY): Frame? = suspendCancellableCoroutine { continuation ->
        val waiting = Handover(continuation)
        takeScreenshot(
            display,
            { it.run() },
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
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
        private const val TRIES = 10
        private const val SOON_MS = 500L
        private const val PATIENT_MS = 6_000L // longer than Android itself waits
        private val current = MutableStateFlow<GuppyAccessibilityService?>(null)

        /** Not null while Android has the service connected. */
        val instance: StateFlow<GuppyAccessibilityService?> = current.asStateFlow()
    }
}
