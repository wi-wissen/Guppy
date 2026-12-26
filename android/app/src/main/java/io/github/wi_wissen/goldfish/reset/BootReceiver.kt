package io.github.wi_wissen.goldfish.reset

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.wi_wissen.goldfish.graph
import kotlin.concurrent.thread

/** Starts the app after switching on and after an update of the app itself. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = context.graph
        when (intent.action) {
            // A PIN that a pupil set would keep the tablet closed. Remove it before anyone needs it.
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> if (graph.reset.isBootResetDue()) {
                val pending = goAsync()
                thread(name = "screen-lock") {
                    try {
                        graph.policies.removeScreenLock()
                    } catch (e: Exception) {
                        Log.w("Guppy", "screen lock not removed: ${e.javaClass.simpleName}")
                    } finally {
                        pending.finish()
                    }
                }
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> graph.onUnlocked()
        }
    }
}
