package io.github.wi_wissen.goldfish.admin

import android.util.Log
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.store.LocalState

/**
 * `"all_apps": false` in android.json: what the school has not put on the start screen pauses, so no link, no other app
 * and no recent app opens it either. The data of a paused app stay until the reset, which empties it as always.
 */
class SchoolHome(
    private val control: DeviceControl,
    private val state: LocalState,
    /** Null: everything may be opened. */
    private val layout: () -> HomeLayout?,
    /** What the start screen would show without a layout. */
    private val offered: () -> List<String>,
    private val browsers: () -> List<String>,
    /** The kiosk may name other apps. */
    private val kiosk: () -> Set<String>,
    /** What the classroom pauses is its own matter. */
    private val pausedElsewhere: () -> Set<String>,
) {
    /** After a change of the configuration, the kiosk or a block, and when an app was installed. */
    @Synchronized
    fun apply(alsoOpen: Set<String> = emptySet()) {
        val home = layout()?.takeIf { !it.allApps }
        val pause = if (home == null) emptySet() else {
            val named = home.items.toSet() + kiosk() + alsoOpen
            // A website on the start screen needs its browser.
            val needed = if (named.any { "://" in it }) named + browsers() else named
            offered().toSet() - needed
        }
        try {
            val release = state.pausedApps - pause
            control.setSuspended((release - pausedElsewhere()).toList(), false)
            state.pausedApps = pause // before it holds, so that nothing stays paused unnoticed
            val refused = control.setSuspended(pause.toList(), true)
            if (refused.isNotEmpty()) Log.w("Guppy", "${refused.size} apps cannot pause")
        } catch (e: RuntimeException) {
            Log.w("Guppy", "apps not paused: ${e.javaClass.simpleName}")
        }
    }

    /** Before the app gives the tablet back. */
    @Synchronized
    fun releaseAll() {
        control.setSuspended(state.pausedApps.toList(), false)
        state.pausedApps = emptySet()
    }
}
