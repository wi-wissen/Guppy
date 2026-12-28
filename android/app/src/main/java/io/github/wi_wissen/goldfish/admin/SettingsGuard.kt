package io.github.wi_wissen.goldfish.admin

import android.os.Build
import android.os.UserManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Pupils do not get into Android's settings. Up to Android 14 a device owner may suspend that app; it survives a
 * restart. Android 15 and newer refuse it: there the most important pages are closed one by one, and the accessibility
 * service leads back to the start screen, or without it [SettingsWatch].
 *
 * Android's own bar, notifications and quick settings stay open. Up to Android 14 every way from there into the settings
 * ends at Android's "not allowed", because the app is suspended.
 *
 * Never hide the app: until the first unlock after a restart, Android's stand-in for the start screen is part of it.
 * Without it Android 11, 14 and 15 do not finish starting ("No home screen found").
 *
 * The suspension is lifted before a restart and set again only in a session that has begun: whatever goes wrong while
 * starting, the settings are not what keeps the tablet closed.
 */
class SettingsGuard(
    private val control: DeviceControl,
    private val settingsPackage: () -> String,
    private val tiles: QuickTiles,
    private val kept: KeptSettings,
    /** On a pupil tablet, after the reset that begins the session. */
    private val mayClose: () -> Boolean,
) {
    @Volatile
    private var state = State.UNKNOWN

    private enum class State { UNKNOWN, OPEN, SUSPENDED, LED_AWAY }

    /** The accessibility service or [SettingsWatch] has to lead away from the settings. */
    val leadsAway: Boolean get() = state == State.LED_AWAY

    private val leading = MutableStateFlow(false)

    /** [leadsAway], and when that changes. */
    val isLeading: StateFlow<Boolean> = leading.asStateFlow()

    val isClosed: Boolean get() = state == State.SUSPENDED || state == State.LED_AWAY

    @Synchronized
    fun close() {
        if (!mayClose()) return open()
        attempt("status bar") { control.setStatusBarClosed(false) } // an older version of Guppy has closed it for good
        tiles.close()
        if (isClosed) return
        // After an update of the app in the middle of a session, a pupil may have changed something.
        if (state == State.OPEN || !kept.isKnown) attempt("remember") { kept.remember() }
        rules().forEach { attempt(it) { control.setRestriction(it, true) } }
        val suspended = attempt("suspend") { control.setSuspended(listOf(settingsPackage()), true).isEmpty() } == true
        state = if (suspended) State.SUSPENDED else State.LED_AWAY
        leading.value = !suspended
    }

    /** For an admin, on a teacher tablet, before a restart, and when the tablet is given back. */
    @Synchronized
    fun open() {
        if (state == State.OPEN) return
        attempt("suspend") { control.setSuspended(listOf(settingsPackage()), false) }
        rules().forEach { attempt(it) { control.setRestriction(it, false) } }
        attempt("status bar") { control.setStatusBarClosed(false) }
        tiles.open()
        state = State.OPEN
        leading.value = false
    }

    private fun <T> attempt(name: String, action: () -> T): T? = try {
        action()
    } catch (e: RuntimeException) {
        Log.w("Guppy", "settings, $name: ${e.javaClass.simpleName}")
        null
    }

    companion object {
        const val OPEN_MINUTES = 10

        /** Brightness, volume and rotation stay free, see [io.github.wi_wissen.goldfish.controls.DeviceControls]. The app itself may still change the Wi-Fi. */
        fun rules(version: Int = Build.VERSION.SDK_INT): List<String> = buildList {
            add(UserManager.DISALLOW_CONFIG_WIFI)
            add(UserManager.DISALLOW_CONFIG_BLUETOOTH)
            add(UserManager.DISALLOW_CONFIG_LOCATION)
            add(UserManager.DISALLOW_CONFIG_TETHERING)
            add(UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS)
            add(UserManager.DISALLOW_CONFIG_VPN)
            add(UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
            add(UserManager.DISALLOW_NETWORK_RESET)
            add(UserManager.DISALLOW_AIRPLANE_MODE)
            add(UserManager.DISALLOW_CONFIG_DATE_TIME)
            add(UserManager.DISALLOW_CONFIG_LOCALE)
            add(UserManager.DISALLOW_CONFIG_CREDENTIALS)
            add(UserManager.DISALLOW_APPS_CONTROL)
            add(UserManager.DISALLOW_SET_WALLPAPER) // the app itself still may
            if (version >= Build.VERSION_CODES.TIRAMISU) add(UserManager.DISALLOW_CHANGE_WIFI_STATE)
            if (version >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) add(UserManager.DISALLOW_CONFIG_DEFAULT_APPS)
        }
    }
}
