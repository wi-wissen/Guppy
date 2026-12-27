package io.github.wi_wissen.goldfish.kiosk

import android.util.Log
import io.github.wi_wissen.goldfish.admin.DeviceControl
import kotlinx.coroutines.flow.Flow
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
    suspend fun follow(rules: Flow<ScreenRule>) = rules.map(::closes).distinctUntilChanged().collect { closed ->
        val app = fileApp() ?: return@collect
        try {
            if (control.setSuspended(listOf(app), closed).isNotEmpty()) Log.w("Guppy", "the file app is not suspended")
            // Suspending keeps new windows from opening, this ends the ones that are open.
            if (closed && !control.clearAppData(app)) Log.w("Guppy", "the file app was not closed")
        } catch (e: RuntimeException) {
            Log.w("Guppy", "file app: ${e.javaClass.simpleName}")
        }
    }

    private fun closes(rule: ScreenRule): Boolean = rule.kiosk?.let { ownPackage !in it && fileApp() !in it } ?: false

    /** When the tablet is given back. */
    fun open() {
        fileApp()?.let { runCatching { control.setSuspended(listOf(it), false) } }
    }
}
