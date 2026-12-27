package io.github.wi_wissen.goldfish.classroom

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager

/**
 * Whether somebody looks at the tablet, and whether it has power. On the charger there is nothing to save, and it can
 * go on with its screen off.
 */
internal data class Use(val screenOn: Boolean, val charging: Boolean) {
    val awake get() = screenOn || charging

    companion object {
        /** What tells of a change. */
        fun changes() = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }

        /** [change]: what has just been told; the state of the battery follows a little later. */
        fun now(context: Context, change: Intent? = null): Use {
            val charging = when (change?.action) {
                Intent.ACTION_POWER_CONNECTED -> true
                Intent.ACTION_POWER_DISCONNECTED -> false
                else -> context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            }
            return Use(context.getSystemService(PowerManager::class.java).isInteractive, charging)
        }
    }
}
