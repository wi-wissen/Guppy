package io.github.wi_wissen.goldfish.setup

import android.util.Log
import io.github.wi_wissen.goldfish.admin.DeviceControl
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.DeviceConfig
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * A tablet that came by a QR code without settings waits for the cable (docs/SETUP-PROTOCOL.md, "Station"). Guppy is the
 * home screen then, shows nothing but that page, and switches USB debugging on itself. Only for a while: nobody may
 * find a tablet days later that lets a computer in. Android asks the person in any case.
 */
class Station(
    private val scope: CoroutineScope,
    private val control: DeviceControl,
    private val staged: SetupStore,
    private val state: LocalState,
    private val bootCount: () -> Int,
    /** Since the start of the tablet. */
    private val clock: () -> Long,
) {
    private val open = MutableStateFlow(false)

    /** A computer may ask to be let in. */
    val isOpen: StateFlow<Boolean> = open.asStateFlow()

    private val staging = MutableStateFlow<String?>(null)

    /** The name the computer has sent, before it is taken over: so a person sees which tablet is which. */
    val name: StateFlow<String?> = staging.asStateFlow()

    private var closing: Job? = null

    val isWaiting: Boolean get() = state.station && !state.finished && control.isDeviceOwner

    /** Android's assistant ends without settings. */
    fun begin() {
        if (state.finished || !control.isDeviceOwner) return
        state.station = true
        attempt("home") { control.setAsHome(true) }
        open()
    }

    /** The page is there, or the app has started: open after a restart, and closed if the time is over. */
    @Synchronized
    fun appear() {
        if (!isWaiting) return
        val until = state.stationUntil?.takeIf { it.first == bootCount() }?.second ?: return open()
        if (until > clock()) keepOpen(until) else if (open.value || staged.hasFiles()) close()
    }

    /** Power or USB is connected, or somebody has tapped the button. */
    @Synchronized
    fun open() {
        if (!isWaiting) return
        attempt("adb") { control.setUsbDebugging(true) }
        keepOpen(clock() + LIMIT_MS)
    }

    /** The computer has sent or asked something. */
    @Synchronized
    fun touched() {
        if (isWaiting) keepOpen(clock() + LIMIT_MS)
    }

    private fun keepOpen(until: Long) {
        state.stationUntil = bootCount() to until
        val device = staged.files()[ConfigFile.DEVICE]
        staging.value = device?.let { GoldfishConfig.parse(ConfigFile.DEVICE, it).getOrNull() as? DeviceConfig }?.name
        open.value = true
        closing?.cancel()
        closing = scope.launch {
            delay(until - clock())
            close()
        }
    }

    @Synchronized
    private fun close() {
        if (!isWaiting) return
        attempt("adb") { control.setUsbDebugging(false) }
        staged.clear() // among it the admin password
        staging.value = null
        open.value = false
    }

    /** Set up, or given back. */
    @Synchronized
    fun end() {
        closing?.cancel()
        state.station = false
        state.stationUntil = null
        staging.value = null
        open.value = false
    }

    private fun attempt(name: String, action: () -> Unit) = try {
        action()
    } catch (e: RuntimeException) {
        Log.w("Guppy", "station, $name: ${e.javaClass.simpleName}")
    }

    companion object {
        const val LIMIT_MS = 30 * 60_000L
    }
}
