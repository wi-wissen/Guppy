package io.github.wi_wissen.goldfish.setup

import android.provider.Settings
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What only a person can switch on, on a page of Android. [id] is the name in docs/SETUP-PROTOCOL.md. */
enum class GuidedSwitch(val id: String, val page: String) {
    /** The accessibility service: remote control, and the note that somebody watches. */
    REMOTE_CONTROL("remote_control", Settings.ACTION_ACCESSIBILITY_SETTINGS),
}

/**
 * The setup is not finished before every switch is on: until then the home screen shows the page with the missing one,
 * also after a restart. Once all were on, that is over for good: what is lost later never stops a class.
 */
class GuidedSwitches(
    private val state: LocalState,
    private val isOn: (GuidedSwitch) -> Boolean,
    /** All switches are on, for the first time. */
    private val onComplete: () -> Unit,
) {
    private val open = MutableStateFlow(if (state.switchesPending) GuidedSwitch.entries.toList() else emptyList())

    /** What keeps the setup open, empty: nothing. */
    val missing: StateFlow<List<GuidedSwitch>> = open.asStateFlow()

    val pending: Boolean get() = state.switchesPending

    /** Looks again. Cheap, so whoever comes back from somewhere calls it. */
    fun check(): List<GuidedSwitch> {
        val complete = synchronized(this) {
            open.value = if (state.switchesPending) GuidedSwitch.entries.filterNot(isOn) else emptyList()
            // Before the finish nothing can be complete: the configuration is still missing.
            (state.finished && state.switchesPending && open.value.isEmpty()).also { if (it) state.switchesPending = false }
        }
        if (complete) onComplete()
        return open.value
    }
}
