package io.github.wi_wissen.goldfish.admin

import android.os.Build
import android.util.Log
import io.github.wi_wissen.goldfish.store.LocalState

/**
 * The tiles of Android's quick settings on a pupil tablet: only those that change nothing for the next person. A pupil may
 * arrange them, then the list is written again.
 *
 * That needs the right the setup over USB brings, and Android 11 to 14. Newer versions keep a list of their own and undo
 * every other at once (measured on 15 and 16), so there all tiles stay, and Android's own refusals.
 */
class QuickTiles(private val control: DeviceControl, private val state: LocalState, private val version: Int = Build.VERSION.SDK_INT) {
    @Volatile
    private var isKept = false
    private val watched by lazy { control.onQuickTilesChanged { if (isKept) write() } }

    private val works get() = version < Build.VERSION_CODES.VANILLA_ICE_CREAM && control.canSetAids // the same right

    @Synchronized
    fun close() {
        if (!works) return
        if (state.tilesBefore == null) state.tilesBefore = control.quickTiles.orEmpty()
        isKept = true
        watched
        write()
    }

    /** For an admin, on a teacher tablet, and when the tablet is given back. */
    @Synchronized
    fun open() {
        isKept = false
        val before = state.tilesBefore ?: return
        if (!attempt { control.quickTiles = before.ifEmpty { null } }) return
        state.tilesBefore = null
    }

    private fun write() {
        attempt { if (control.quickTiles != LIST) control.quickTiles = LIST }
    }

    private fun attempt(action: () -> Unit): Boolean = try {
        action()
        true
    } catch (e: RuntimeException) {
        Log.w("Guppy", "tiles not written: ${e.javaClass.simpleName}")
        false
    }

    companion object {
        /** Rotation, do not disturb, torch, dark, night light. An unknown name is left out by Android. */
        const val LIST = "rotation,dnd,flashlight,dark,night"
    }
}
