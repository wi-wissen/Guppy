package io.github.wi_wissen.goldfish.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.ClassroomOverlay
import io.github.wi_wissen.goldfish.classroom.Frame
import io.github.wi_wissen.goldfish.desktop.monitors
import io.github.wi_wissen.goldfish.graph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Remote control, single pictures of the screen, and the note "Fernansicht aktiv" above every app. It asks for
 * no events but the opening of Android's settings, which are closed for pupils.
 */
class GuppyAccessibilityService : AccessibilityService() {
    val injector = InputInjector(this)
    private var overlay: ClassroomOverlay? = null

    override fun onServiceConnected() {
        overlay = overlay ?: ClassroomOverlay(this, graph)
        serviceInfo = serviceInfo.apply {
            val filter = Runtime.getRuntime().exec(arrayOf("getprop", "debug.guppy.filter")).inputStream.bufferedReader().readText().trim()
            android.util.Log.w("GuppyTrial", "filter '$filter'")
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED
            packageNames = if (filter == "off") null else arrayOf(graph.catalog.settingsPackage(), "com.google.android.permissioncontroller", "com.android.permissioncontroller")
        }
        current.value = this
        for (name in listOf("com.google.android.permissioncontroller", "com.android.permissioncontroller")) try {
            val info = packageManager.getPackageInfo(name, android.content.pm.PackageManager.GET_ACTIVITIES)
            info.activities?.forEach { android.util.Log.w("GuppyTrial", "label ${it.name} = ${it.loadLabel(packageManager)}") }
            val r = packageManager.getResourcesForApplication(name)
            for (key in listOf("safety_center_dashboard_page_title", "default_apps", "app_permission_manager", "app_permissions", "app_name", "privacy_dashboard_title", "permission_history_title", "unused_apps", "special_app_access")) {
                val id = r.getIdentifier(key, "string", "com.android.permissioncontroller").takeIf { it != 0 } ?: r.getIdentifier(key, "string", name)
                android.util.Log.w("GuppyTrial", "string $key = ${if (id == 0) null else r.getString(id)}")
            }
        } catch (e: Exception) { android.util.Log.w("GuppyTrial", "$name: $e") }
    }

    /** Only the settings of Android are reported here, see `res/xml/accessibility_service.xml`. */
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        android.util.Log.w("GuppyTrial", "event ${AccessibilityEvent.eventTypeToString(event.eventType)} ${event.packageName} ${event.className} leads=${graph.settingsGuard.leadsAway} active=${rootInActiveWindow?.packageName} windows=${windows.map { w -> val r = android.graphics.Rect(); w.getBoundsInScreen(r); "${w.type}:${w.title}:${w.isActive}:${r.toShortString()}:${w.root?.packageName}" }}")
        if (!graph.settingsGuard.leadsAway || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val name = event.className?.toString().orEmpty()
        // The app for permissions is needed by other apps; only its overview of the security belongs to the settings.
        if (event.packageName?.endsWith("permissioncontroller") == true && "safetycenter" !in name) return
        performGlobalAction(GLOBAL_ACTION_HOME)
        Toast.makeText(this, R.string.settings_closed, Toast.LENGTH_LONG).show()
    }

    override fun onInterrupt() = Unit

    /** The display somebody is working on: the one with the window in use. */
    fun displayInUse(): Int {
        val all = windowsOnAllDisplays
        for (at in 0 until all.size()) {
            if (all.valueAt(at).any { it.isFocused }) return all.keyAt(at)
        }
        return Display.DEFAULT_DISPLAY
    }

    /** Connected monitors on which something else than this overlay is open, so they do not just repeat the tablet. */
    fun monitorsWithWindows(): Map<Int, Display> {
        val monitors = getSystemService(DisplayManager::class.java).monitors()
        if (monitors.isEmpty()) return emptyMap()
        val all = windowsOnAllDisplays
        return monitors.associateBy { it.displayId }
            .filterKeys { id -> all.get(id).orEmpty().any { it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY } }
    }

    /** The package of the window in use, null if Android does not tell. */
    fun appInFront(): String? = rootInActiveWindow?.packageName?.toString()

    override fun onDestroy() {
        current.compareAndSet(this, null)
        overlay?.close()
        overlay = null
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
        private val current = MutableStateFlow<GuppyAccessibilityService?>(null)

        /** Not null while Android has the service connected. */
        val instance: StateFlow<GuppyAccessibilityService?> = current.asStateFlow()
    }
}
