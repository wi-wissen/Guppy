package io.github.wi_wissen.goldfish.kiosk

import android.util.Log
import io.github.wi_wissen.goldfish.admin.DeviceControl
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * A kiosk without files, for example an exam with one app. That Android's file app is not on the list of the kiosk is
 * not enough: every app may ask for the file dialog, which belongs to that app and stands in its window, also when it
 * was opened before the kiosk began. So the file app itself is out of use meanwhile.
 */
class FileGuard(
    private val control: DeviceControl,
    private val ownPackage: String,
    private val fileApp: () -> String?,
) {
    private val gapNow = MutableStateFlow(false)

    /** A kiosk without files is on, but Android did not let the file app be stopped: apps may still reach files. */
    val gap: StateFlow<Boolean> = gapNow.asStateFlow()

    /**
     * The first rule counts as a change too: a suspension stays in Android over a restart, while a kiosk for an hour
     * does not.
     */
    suspend fun follow(rules: Flow<ScreenRule>) = rules.map(::closes).distinctUntilChanged().collect { closed ->
        val app = fileApp()
        // Suspending keeps new windows from opening, clearing ends the ones that are open.
        val done = app == null || suspend(app, closed) && (!closed || clear(app))
        if (!done) Log.w("Guppy", "the file app is not ${if (closed) "stopped" else "back"}")
        gapNow.value = closed && !done
    }

    private fun suspend(app: String, on: Boolean): Boolean = try {
        control.setSuspended(listOf(app), on).isEmpty()
    } catch (e: RuntimeException) {
        Log.w("Guppy", "file app: ${e.javaClass.simpleName}")
        false
    }

    private suspend fun clear(app: String): Boolean = try {
        control.clearAppData(app)
    } catch (e: RuntimeException) {
        Log.w("Guppy", "file app: ${e.javaClass.simpleName}")
        false
    }

    /** For the device test: whether an exam could rely on it. Outside of such a kiosk it tries it for a moment. */
    fun works(now: ScreenRule): Boolean {
        if (closes(now)) return !gap.value
        val app = fileApp() ?: return true
        return suspend(app, true).also { suspend(app, false) }
    }

    private fun closes(rule: ScreenRule): Boolean = rule.kiosk?.let { ownPackage !in it && fileApp() !in it } ?: false

    /** When the tablet is given back. */
    fun open() {
        fileApp()?.let { suspend(it, false) }
    }
}
