package io.github.wi_wissen.goldfish.admin

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.os.UserHandle
import android.util.Log
import io.github.wi_wissen.goldfish.graph
import kotlin.concurrent.thread

/** The device owner component: `io.github.wi_wissen.goldfish/.admin.AdminReceiver`. */
class AdminReceiver : DeviceAdminReceiver() {
    /** Android has found an update of itself, or it is installed. It may say so several times. */
    override fun onSystemUpdatePending(context: Context, intent: Intent, receivedTime: Long) = context.graph.onAndroidUpdate()

    /** Android has no rule against a screen lock, and one set by a pupil would shut out everybody else. */
    override fun onPasswordChanged(context: Context, intent: Intent, user: UserHandle) {
        val pending = goAsync()
        thread(name = "screen-lock") {
            try {
                context.graph.removePupilsScreenLock()
            } catch (e: Exception) {
                Log.w("Guppy", "screen lock not removed: ${e.javaClass.simpleName}")
            } finally {
                pending.finish()
            }
        }
    }
}
