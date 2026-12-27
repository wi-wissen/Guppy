package io.github.wi_wissen.goldfish.setup

import android.content.Context
import android.content.Intent
import android.provider.Settings
import io.github.wi_wissen.goldfish.notices.NoticeListener
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What only a person can switch on, on a page of Android. [id] is the name in docs/SETUP-PROTOCOL.md. */
enum class GuidedSwitch(val id: String, private val page: String) {
    /** The accessibility service: remote control, and the note that somebody watches. */
    REMOTE_CONTROL("remote_control", Settings.ACTION_ACCESSIBILITY_SETTINGS),

    /** The access to notifications: Guppy shows those of the apps a school allows. */
    NOTIFICATIONS("notifications", Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS);

    /** Android's page with the switch, or with the list it is in. */
    fun open(context: Context): Intent = Intent(page).apply {
        if (this@GuidedSwitch == NOTIFICATIONS) {
            putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, NoticeListener.component(context).flattenToString())
        }
    }
}

/**
 * The setup is not finished before every switch is on: until then the home screen shows the page with the missing one,
 * also after a restart. Once all were on, that is over for good: what is lost later never stops a class.
 */
class GuidedSwitches(
    private val state: LocalState,
    private val isOn: (GuidedSwitch) -> Boolean,
    /** One more is on, and whether that was the last one: then the setup is finished, once and for all. */
    private val onTurnedOn: (complete: Boolean) -> Unit,
) {
    private val open = MutableStateFlow(if (state.switchesPending) GuidedSwitch.entries.toList() else emptyList())

    /** What keeps the setup open, empty: nothing. */
    val missing: StateFlow<List<GuidedSwitch>> = open.asStateFlow()

    val pending: Boolean get() = state.switchesPending

    /** Looks again. Cheap, so whoever comes back from somewhere calls it. */
    fun check(): List<GuidedSwitch> {
        var fewer = false
        val complete = synchronized(this) {
            val before = open.value.size
            open.value = if (state.switchesPending) GuidedSwitch.entries.filterNot(isOn) else emptyList()
            fewer = open.value.size < before
            // Before the finish nothing can be complete: the configuration is still missing.
            (state.finished && state.switchesPending && open.value.isEmpty()).also { if (it) state.switchesPending = false }
        }
        if (complete || fewer) onTurnedOn(complete)
        return open.value
    }
}
