package io.github.wi_wissen.goldfish.admin

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android's bar with its notifications and quick settings. While somebody works with the tablet it cannot be pulled down,
 * on that of a teacher too: Guppy has its own, see [io.github.wi_wissen.goldfish.bar.TopPanel]. Clock, Wi-Fi and battery
 * stay in it. It is open while an admin has opened Android's settings, and before a restart.
 */
class AndroidBar(
    private val control: DeviceControl,
    /** On a tablet that is set up, after the reset that begins the session, not in a further account. */
    private val mayClose: () -> Boolean,
) {
    private val closed = MutableStateFlow(false)

    /** Then Guppy shows its own. Never while Android refuses: a person must not be without both. */
    val isClosed: StateFlow<Boolean> = closed.asStateFlow()

    @Synchronized
    fun close() = set(mayClose())

    @Synchronized
    fun open() = set(false)

    private fun set(close: Boolean) {
        closed.value = try {
            control.setStatusBarClosed(close)
            close
        } catch (e: RuntimeException) {
            Log.w("Guppy", "status bar: ${e.javaClass.simpleName}")
            false
        }
    }
}
