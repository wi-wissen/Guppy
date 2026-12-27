package io.github.wi_wissen.goldfish.kiosk

import android.app.ActivityManager
import android.content.Context
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.graph
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * While this activity is in front, it enters and leaves lock task mode as the rule demands. Only for the home screen,
 * which comes to the front whenever something begins to hold the pupil. Android ends the mode only for the page that
 * began it: if another page of this app had, the home screen would be closed and started again without end.
 */
fun ComponentActivity.followScreenRule() {
    lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.RESUMED) {
            graph.kiosk.screen.map { it.pinned }.distinctUntilChanged().collectLatest { pinned ->
                // Android refuses while another window is just moving to the front.
                while (!setPinned(pinned)) {
                    delay(500)
                    // It also refuses while somebody works at a monitor: then the tablet needs the focus first.
                    if (pinned && !hasWindowFocus()) graph.focusHome()
                }
            }
        }
    }
}

/** Returns whether the mode is as wanted. */
private fun ComponentActivity.setPinned(pinned: Boolean): Boolean {
    if (pinned == isPinned() || !graph.control.isDeviceOwner) return true
    try {
        if (pinned) startLockTask() else stopLockTask()
    } catch (e: RuntimeException) {
        Log.w("Guppy", "lock task not changed to $pinned: ${e.javaClass.simpleName} ${e.message}")
    }
    return pinned == isPinned()
}

/**
 * Whatever begins to hold the pupil works only when the home screen comes to the front, and after a restart somebody
 * may be faster and have an app open. So it is brought there until Android's lock task mode is on.
 */
suspend fun AppGraph.keepPupilHeld() {
    kiosk.screen.map { it.pinned }.distinctUntilChanged().collectLatest { pinned ->
        if (!pinned || !control.isDeviceOwner) return@collectLatest
        delay(BESIDE_MS) // usually it is there already, or on its way
        while (!context.isPinned()) {
            if (isSetUp()) focusHome()
            delay(AGAIN_MS)
        }
    }
}

/** Android's own assistant has ended. Before that, nothing may push it aside. */
private fun AppGraph.isSetUp() = Settings.Secure.getInt(context.contentResolver, "user_setup_complete", 0) == 1

private const val BESIDE_MS = 300L
private const val AGAIN_MS = 1_000L

/** Android's lock task mode is on. */
fun Context.isPinned(): Boolean =
    getSystemService(ActivityManager::class.java).lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
