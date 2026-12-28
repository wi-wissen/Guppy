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

/**
 * Which page began the lock task mode. Android ends it only for that one. Any other that tries is closed, Android opens
 * a new start screen in its place, that one tries as well, and so on without end.
 */
class Pin {
    private var owner: Int? = null
    private var tried: Int? = null

    fun began(task: Int) = synchronized(this) {
        owner = task
        tried = null
    }

    /** After a crash nobody knows the owner. Then one page may try, once. */
    fun mayEnd(task: Int): Boolean = synchronized(this) {
        if (owner != null) return owner == task
        if (tried != null && tried != task) return false
        tried = task
        true
    }
}

/** Returns whether the mode is as wanted. */
private fun ComponentActivity.setPinned(pinned: Boolean): Boolean {
    if (pinned == isPinned() || !graph.control.isDeviceOwner) return true
    try {
        if (pinned) {
            startLockTask()
            if (isPinned()) graph.pin.began(taskId)
        } else if (graph.pin.mayEnd(taskId)) {
            stopLockTask()
        } else {
            Log.w("Guppy", "lock task mode belongs to a page that is gone")
            graph.kiosk.release()
        }
    } catch (e: RuntimeException) {
        Log.w("Guppy", "lock task not changed to $pinned: ${e.javaClass.simpleName} ${e.message}")
    }
    return pinned == isPinned()
}

/**
 * Whatever begins to hold the pupil works only when the home screen comes to the front, and after a restart somebody
 * may be faster and have an app open. So it is brought there until Android's lock task mode is on. The same when a lock
 * page or a cover ends: the mode does not end by itself while something else is in front.
 */
suspend fun AppGraph.keepPupilHeld() {
    var wasShut = false
    kiosk.screen.map { it.pinned to it.shut }.distinctUntilChanged().collectLatest { (pinned, shut) ->
        // The end of a kiosk waits until somebody comes home: Android closes its apps with it.
        val ends = !pinned && wasShut
        wasShut = shut
        if (!pinned && !ends || !control.isDeviceOwner) return@collectLatest
        delay(BESIDE_MS) // usually it is there already, or on its way
        while (context.isPinned() != pinned && repair.value == AppGraph.Repair.NONE) {
            if (isSetUp() && !accounts.away.value) focusHome()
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
