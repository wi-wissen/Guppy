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
 * service leads back to the start screen.
 *
 * Android's notifications and quick settings are closed on every tablet, also on that of a teacher: Guppy has its own, the
 * same everywhere.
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
    /** On a pupil tablet, after the reset that begins the session. */
    private val mayClose: () -> Boolean,
    /** On every tablet that is set up, in the same session. */
    private val mayCloseBar: () -> Boolean = mayClose,
) {
    @Volatile
    private var state = State.UNKNOWN

    private enum class State { UNKNOWN, OPEN, SUSPENDED, LED_AWAY, ONE_PAGE }

    /** In [State.ONE_PAGE]: the class of that page, and how the settings were closed before. */
    private var page = ""
    private var before = State.LED_AWAY

    /** The accessibility service has to lead away from the settings. */
    val leadsAway: Boolean get() = state == State.LED_AWAY || state == State.ONE_PAGE

    private val statusBar = MutableStateFlow(false)

    /** What this process has done with it. Null: nothing yet, it may be closed from before. */
    private var bar: Boolean? = null

    /** Then Guppy offers its own. */
    val isStatusBarClosed: StateFlow<Boolean> = statusBar.asStateFlow()

    /** The quick settings are open although they should not be. */
    @Volatile
    var statusBarRefused = false
        private set

    /** Also while one page of them is open. */
    val isClosed: Boolean get() = state == State.SUSPENDED || leadsAway

    val onePage: Boolean get() = state == State.ONE_PAGE

    /** A window of the settings that needs no leading away: the open page, or a dialog, which has no name of its own. */
    fun isOnPage(window: String): Boolean = onePage && (window == page || window.startsWith("android.") || window.startsWith("androidx."))

    /** Everything else stays closed, and the rules hold. The caller sees to it that somebody leads away. */
    @Synchronized
    fun openPage(name: String): Boolean {
        if (!isClosed) return false
        if (state == State.SUSPENDED && attempt("suspend") { control.setSuspended(listOf(settingsPackage()), false) } == null) return false
        if (state != State.ONE_PAGE) before = state
        page = name
        state = State.ONE_PAGE
        return true
    }

    /** False: no page was open. */
    @Synchronized
    fun closePage(): Boolean {
        if (state != State.ONE_PAGE) return false
        if (before == State.SUSPENDED) suspendSettings() else state = before
        return true
    }

    @Synchronized
    fun close() {
        if (mayCloseBar()) {
            statusBarRefused = attempt("status bar") { control.setStatusBarClosed(true) } == null
            statusBar.value = !statusBarRefused
            bar = true
        } else {
            openBar()
        }
        if (!mayClose()) return openSettings()
        if (isClosed) return
        rules().forEach { attempt(it) { control.setRestriction(it, true) } }
        suspendSettings()
    }

    private fun suspendSettings() {
        val suspended = attempt("suspend") { control.setSuspended(listOf(settingsPackage()), true).isEmpty() } == true
        state = if (suspended) State.SUSPENDED else State.LED_AWAY
    }

    /** For an admin, before a restart, and when the tablet is given back. */
    @Synchronized
    fun open() {
        openBar()
        openSettings()
    }

    private fun openBar() {
        if (bar == false) return
        attempt("status bar") { control.setStatusBarClosed(false) }
        statusBar.value = false
        bar = false
    }

    private fun openSettings() {
        if (state == State.OPEN) return
        attempt("suspend") { control.setSuspended(listOf(settingsPackage()), false) }
        rules().forEach { attempt(it) { control.setRestriction(it, false) } }
        state = State.OPEN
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
