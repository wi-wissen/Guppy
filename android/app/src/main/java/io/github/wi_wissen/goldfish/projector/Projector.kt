package io.github.wi_wissen.goldfish.projector

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.media.MediaRouter
import android.provider.Settings
import android.util.Log
import io.github.wi_wissen.goldfish.ProjectorActivity
import io.github.wi_wissen.goldfish.desktop.DesktopState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The teacher's tablet on a projector with Miracast. The maker of the tablet brings it or not, and only the system may
 * search and connect, so Guppy opens the maker's page (docs/MIRACAST.md). Not tried on a real device: emulators have no
 * Wi-Fi Direct.
 */
class Projector(
    private val context: Context,
    private val scope: CoroutineScope,
    desktop: StateFlow<DesktopState>,
    /** A teacher is here, and nothing is locked. */
    private val mayOffer: () -> Boolean,
    /** The only way into Android's settings while they are closed. */
    private val pages: OnePage,
) {
    private val packages get() = context.packageManager

    /** Whoever stands in front of a second display sees what is on the tablet, by cable as well as by radio. */
    val secondDisplay: StateFlow<Boolean> = desktop.map { it.monitor != null }
        .stateIn(scope, SharingStarted.Eagerly, desktop.value.monitor != null)

    private val current = MutableStateFlow<String?>(null)

    /** The name of the projector while it is connected by radio, null otherwise. Android does not tell apps when it is still connecting. */
    val connected: StateFlow<String?> = current.asStateFlow()

    private val follow = object : MediaRouter.SimpleCallback() {
        override fun onRouteSelected(router: MediaRouter, type: Int, info: MediaRouter.RouteInfo) = refresh()
        override fun onRouteUnselected(router: MediaRouter, type: Int, info: MediaRouter.RouteInfo) = refresh()
        override fun onRouteChanged(router: MediaRouter, info: MediaRouter.RouteInfo) = refresh()
        override fun onRouteRemoved(router: MediaRouter, info: MediaRouter.RouteInfo) = refresh()
    }

    /** On the main thread. Listens only, it never searches. */
    fun start() {
        router.addCallback(MediaRouter.ROUTE_TYPE_LIVE_VIDEO, follow)
        refresh()
    }

    private fun refresh() {
        current.value = router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_VIDEO)
            ?.takeIf { it != router.defaultRoute && (it.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_TV || it.supportedTypes and REMOTE_DISPLAY != 0) }
            ?.name?.toString()
    }

    /** Miracast, Google Cast or both: that is up to the maker, and Android has no question for it. Where the page exists it is offered. */
    val isAvailable: Boolean get() = mayOffer() && state == State.READY

    enum class State { READY, NO_PAGE, NO_HELP }

    /** Whether this tablet could, for a teacher. For "Device setup". */
    val state: State
        get() {
            val page = page() ?: return State.NO_PAGE
            return if (pages.mayOpen(page.second.packageName)) State.READY else State.NO_HELP
        }

    private fun isEnabled(name: String): Boolean = try {
        packages.getApplicationInfo(name, 0).enabled
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** The first page this tablet has: Samsung's choice of the projector, then Android's page by its new and old name. */
    fun page(): Pair<Intent, ActivityInfo>? = PAGES.firstNotNullOfOrNull { page ->
        val intent = page().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        packages.resolveActivity(intent, 0)?.activityInfo?.takeIf { it.exported && isEnabled(it.packageName) }?.let { intent to it }
    }

    /** From anywhere, also from above another app: first says what the class will see. */
    fun open() = context.startActivity(Intent(context, ProjectorActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /** The choice of the projector. False: there is no page, or it does not let itself be opened. */
    fun openChoice(): Boolean = try {
        page()?.let { (intent, found) ->
            pages.open(found.packageName, found.targetActivity ?: found.name) { context.startActivity(intent) }
        } == true
    } catch (e: RuntimeException) {
        Log.w("Guppy", "projector page refused: ${e.javaClass.simpleName}")
        false
    }

    /** Android lets every app do this. A cable stays, only a hand ends that one. Whether Samsung's Smart View follows is not proven. */
    fun disconnect() {
        scope.launch(Dispatchers.Main) {
            try {
                if (current.value != null) router.selectRoute(MediaRouter.ROUTE_TYPE_LIVE_VIDEO, router.defaultRoute)
            } catch (e: RuntimeException) {
                Log.w("Guppy", "projector not disconnected: ${e.javaClass.simpleName}")
            }
        }
    }

    private val router: MediaRouter get() = context.getSystemService(MediaRouter::class.java)

    companion object {
        /** MediaRouter.ROUTE_TYPE_REMOTE_DISPLAY, not in the SDK: any display by radio, whatever the maker calls the device. */
        private const val REMOTE_DISPLAY = 1 shl 2

        /** Seen in reports of kiosk software, not documented by Samsung. */
        val SAMSUNG = ComponentName("com.samsung.android.smartmirroring", "com.samsung.android.smartmirroring.CastingActivity")

        private val PAGES = listOf(
            { Intent().setComponent(SAMSUNG) },
            { Intent(Settings.ACTION_CAST_SETTINGS) },
            { Intent("android.settings.WIFI_DISPLAY_SETTINGS") },
        )
    }
}
