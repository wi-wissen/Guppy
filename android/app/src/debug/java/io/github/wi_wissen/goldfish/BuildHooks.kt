package io.github.wi_wissen.goldfish

import android.os.UserManager
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * For android/e2e/run.sh only: the finish of the setup cuts the connection the test needs. If the
 * test asked for it, the lock is written to the log and lifted again after some seconds.
 */
object BuildHooks {
    private const val LOCKED_MS = 3_000L // long enough to see that the lock holds, and every test waits for it
    private val waiting = AtomicInteger()
    private val opened = AtomicInteger()

    /** How often USB debugging was opened again since the app started, 0 while it is about to be. */
    val usbOpened get() = if (waiting.get() == 0) opened.get() else 0

    /** Not in a release: a message could quote a value. */
    fun onFailure(e: Throwable) {
        Log.e("GuppyE2e", "failure", e)
    }

    fun onUsbLocked(graph: AppGraph) {
        val prefs = E2eReceiver.prefs(graph.context)
        if (!prefs.getBoolean("keep_usb", false)) return
        waiting.incrementAndGet()
        graph.scope.launch {
            delay(LOCKED_MS)
            val resolver = graph.context.contentResolver
            val locked = graph.policies.isActive(UserManager.DISALLOW_DEBUGGING_FEATURES)
            val adb = Settings.Global.getInt(resolver, Settings.Global.ADB_ENABLED, -1)
            val evidence = "boot=${graph.bootCount()} restriction=$locked adb_enabled=$adb"
            prefs.edit().putString("usb_evidence", evidence).commit()
            Log.i("GuppyE2e", "usb lock: $evidence")
            graph.control.setRestriction(UserManager.DISALLOW_DEBUGGING_FEATURES, false)
            graph.control.setUsbDebugging(true)
            opened.incrementAndGet()
            waiting.decrementAndGet()
        }
    }
}
