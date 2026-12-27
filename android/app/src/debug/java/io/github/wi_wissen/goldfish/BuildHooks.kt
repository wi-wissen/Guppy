package io.github.wi_wissen.goldfish

import android.os.UserManager
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * For android/e2e/run.sh only: the finish of the setup cuts the connection the test needs. If the
 * test asked for it, the lock is written to the log and lifted again after some seconds.
 */
object BuildHooks {
    /** Not in a release: a message could quote a value. */
    fun onFailure(e: Throwable) {
        Log.e("GuppyE2e", "failure", e)
    }

    fun onUsbLocked(graph: AppGraph) {
        val prefs = E2eReceiver.prefs(graph.context)
        if (!prefs.getBoolean("keep_usb", false)) return
        graph.scope.launch {
            delay(10_000)
            val resolver = graph.context.contentResolver
            val locked = graph.policies.isActive(UserManager.DISALLOW_DEBUGGING_FEATURES)
            val adb = Settings.Global.getInt(resolver, Settings.Global.ADB_ENABLED, -1)
            val evidence = "boot=${graph.bootCount()} restriction=$locked adb_enabled=$adb"
            prefs.edit().putString("usb_evidence", evidence).commit()
            Log.i("GuppyE2e", "usb lock: $evidence")
            graph.control.setRestriction(UserManager.DISALLOW_DEBUGGING_FEATURES, false)
            graph.control.setUsbDebugging(true)
        }
    }
}
