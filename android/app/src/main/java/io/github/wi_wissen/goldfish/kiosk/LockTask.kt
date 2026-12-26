package io.github.wi_wissen.goldfish.kiosk

import android.app.ActivityManager
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.wi_wissen.goldfish.graph
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** While this activity is in front, it enters and leaves lock task mode as the rule demands. */
fun ComponentActivity.followScreenRule() {
    lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.RESUMED) {
            graph.kiosk.screen.map { it.pinned }.distinctUntilChanged().collect(::setPinned)
        }
    }
}

private fun ComponentActivity.setPinned(pinned: Boolean) {
    val isPinned = getSystemService(ActivityManager::class.java).lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
    if (pinned == isPinned || !graph.control.isDeviceOwner) return
    try {
        if (pinned) startLockTask() else stopLockTask()
    } catch (e: RuntimeException) {
        // IllegalStateException when another window came to the front in this moment.
        Log.w("Guppy", "lock task not changed: ${e.javaClass.simpleName}")
    }
}
