package io.github.wi_wissen.goldfish.reset

import android.util.Log
import io.github.wi_wissen.goldfish.apps.UpdateState
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The apps of a new tablet arrive after its setup, and what they replace goes only with a reset. So the tablet resets
 * once more by itself when they are there, as long as nobody has used it. Otherwise the next reset does it.
 */
class FirstReset(
    private val state: LocalState,
    /** The apps of the school. */
    private val listed: () -> Collection<String>,
    private val isInstalled: (String) -> Boolean,
    private val updates: StateFlow<UpdateState>,
    /** The tablet still shows its name after the setup: whoever is at it sets it up, perhaps on a page of Android's settings. */
    private val isSettingUp: StateFlow<Boolean>,
    /** Nobody is signed in and no app is in front. A touch is told to [touched]. */
    private val isUnused: suspend () -> Boolean,
    private val reset: () -> Unit,
) {
    /** The setup was accepted. */
    fun begin() {
        state.firstResetDue = !isComplete()
    }

    /** Somebody has touched the tablet. Whoever still sets it up is not using it yet. */
    fun touched() {
        if (state.firstResetDue && !isSettingUp.value) state.firstResetDue = false
    }

    /** Once per process, while the apps are searched for. An address that never answers must not hold it up for ever. */
    suspend fun follow() {
        if (!state.firstResetDue) return
        withTimeoutOrNull(GIVE_UP_MS) { updates.first { !it.running && isComplete() } }
        isSettingUp.first { !it }
        updates.first { !it.running } // an app half installed cannot be emptied
        if (!state.firstResetDue) return
        state.firstResetDue = false
        if (!isUnused()) return Unit.also { Log.i("Guppy", "the apps of the school are there, but the tablet is in use") }
        Log.i("Guppy", "the apps of the school are there, one more reset")
        reset()
    }

    private fun isComplete() = listed().all(isInstalled)

    companion object {
        const val GIVE_UP_MS = 30 * 60_000L
    }
}
