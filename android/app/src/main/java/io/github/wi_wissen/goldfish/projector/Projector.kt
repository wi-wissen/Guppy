package io.github.wi_wissen.goldfish.projector

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.media.MediaRouter
import android.provider.Settings
import android.util.Log
import io.github.wi_wissen.goldfish.desktop.DesktopState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The teacher's tablet on a projector with Miracast. The maker of the tablet brings it or not, and only the system may
 * search and connect, so Guppy opens the maker's page (docs/MIRACAST.md). Not tried on a real device: emulators have no
 * Wi-Fi Direct.
 */
class Projector(private val context: Context, private val scope: CoroutineScope, desktop: StateFlow<DesktopState>) {
    private val packages get() = context.packageManager

    /** Whoever stands in front of a second display sees what is on the tablet, by cable as well as by radio. */
    val secondDisplay: Flow<Boolean> = desktop.map { it.monitor != null }.distinctUntilChanged()

    /** Three signs, because Android has no question for it. They can still be wrong. */
    val isAvailable: Boolean
        get() = packages.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT) && (isInAndroid() || isEnabled(SAMSUNG.packageName)) && page() != null

    /** Android's own value, which a maker sets. */
    private fun isInAndroid(): Boolean = Resources.getSystem().run {
        val id = getIdentifier("config_enableWifiDisplay", "bool", "android")
        id != 0 && getBoolean(id)
    }

    private fun isEnabled(name: String): Boolean = try {
        packages.getApplicationInfo(name, 0).enabled
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** The first page this tablet has: Samsung's choice of the projector, then Android's page by its new and old name. */
    fun page(): Intent? = PAGES.map { it().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }.firstOrNull { page ->
        packages.resolveActivity(page, 0)?.activityInfo?.run { exported && isEnabled(packageName) } == true
    }

    /** False: there is no page, or it does not let itself be opened. */
    fun open(): Boolean = try {
        page()?.let(context::startActivity) != null
    } catch (e: RuntimeException) {
        Log.w("Guppy", "projector page refused: ${e.javaClass.simpleName}")
        false
    }

    /** Connected by radio. A cable is not meant, and nothing but a hand ends that one. */
    val isWireless: Boolean get() = router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_VIDEO).run {
        this != router.defaultRoute && deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_TV
    }

    /** Android lets every app do this. Whether Samsung's Smart View follows is not proven. */
    fun disconnect() {
        scope.launch(Dispatchers.Main) {
            try {
                if (isWireless) router.selectRoute(MediaRouter.ROUTE_TYPE_LIVE_VIDEO, router.defaultRoute)
            } catch (e: RuntimeException) {
                Log.w("Guppy", "projector not disconnected: ${e.javaClass.simpleName}")
            }
        }
    }

    private val router: MediaRouter get() = context.getSystemService(MediaRouter::class.java)

    companion object {
        /** Seen in reports of kiosk software, not documented by Samsung. */
        val SAMSUNG = ComponentName("com.samsung.android.smartmirroring", "com.samsung.android.smartmirroring.CastingActivity")

        private val PAGES = listOf(
            { Intent().setComponent(SAMSUNG) },
            { Intent(Settings.ACTION_CAST_SETTINGS) },
            { Intent("android.settings.WIFI_DISPLAY_SETTINGS") },
        )
    }
}
