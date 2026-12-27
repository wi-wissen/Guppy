package io.github.wi_wissen.goldfish.kiosk

import android.util.Log
import io.github.wi_wissen.goldfish.admin.DeviceControl
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/**
 * A kiosk without files, for example an exam with one app. That Android's file app is not on the list of the kiosk is
 * not enough: every app may ask for the file dialog, which belongs to that app and stands in its window, also when it
 * was opened before the kiosk began. So the file app itself is out of use meanwhile.
 */
class FileGuard(
    private val control: DeviceControl,
    private val ownPackage: String,
    private val fileApp: () -> String?,
    /** Android's choice of pictures, where it is an app of its own. It opens in every kiosk, also if it is not on the list. */
    private val pictures: () -> Set<String> = { emptySet() },
    /** What the start screen of the school pauses is its own matter. */
    private val pausedElsewhere: () -> Set<String> = { emptySet() },
    /** Apps that offer their files to others. */
    private val givers: () -> Set<String> = { emptySet() },
) {
    private val gapNow = MutableStateFlow(false)

    /** A kiosk without files is on, but Android did not let the file app be stopped: apps may still reach files. */
    val gap: StateFlow<Boolean> = gapNow.asStateFlow()

    /**
     * In every kiosk: apps that offer their files, are not on its list and must not come up in the window of one that
     * is. Android itself lets them, because it looks at the window and not at the app. With "Meine Dateien" on the list
     * only Android's own dialogs are none, also when somebody opens such an app from their menu.
     */
    @Volatile
    var strangers: Set<String> = emptySet()
        private set

    /** What this guard holds at the moment: nobody else may let it go on. */
    @Volatile
    var held: Set<String> = emptySet()
        private set

    /**
     * The first rule counts as a change too: a suspension stays in Android over a restart, while a kiosk for an hour
     * does not.
     */
    suspend fun follow(rules: Flow<ScreenRule>) = rules.map { it.kiosk to closes(it) }.distinctUntilChanged().onEach { (list, closed) ->
        strangers = if (list == null) emptySet() else givers() - list - ownPackage - (if (closed) emptySet() else doors().toSet())
    }.map { (_, closed) -> closed }.distinctUntilChanged().collect { closed ->
        val doors = doors()
        held = if (closed) doors.toSet() else emptySet()
        // Suspending keeps new windows from opening, clearing ends the ones that are open.
        val stopped = suspend(doors, closed)
        val done = (if (closed) doors.map { clear(it) } else emptyList()).all { it } && stopped
        if (!done) Log.w("Guppy", "the file app is not ${if (closed) "stopped" else "back"}")
        gapNow.value = closed && !done
    }

    private fun doors(): List<String> = (setOfNotNull(fileApp()) + pictures()).toList()

    private fun suspend(apps: List<String>, on: Boolean): Boolean = try {
        control.setSuspended(if (on) apps else apps - pausedElsewhere(), on).isEmpty()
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
        val doors = doors()
        return suspend(doors, true).also { suspend(doors, false) }
    }

    /** Whether [rule] is a kiosk without files. */
    fun closes(rule: ScreenRule): Boolean = rule.kiosk?.let { ownPackage !in it && fileApp() !in it } ?: false

    /** When the tablet is given back. */
    fun open() {
        held = emptySet()
        suspend(doors(), false)
    }
}
