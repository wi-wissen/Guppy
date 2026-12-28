package io.github.wi_wissen.goldfish.admin

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * In Android's quick settings a pupil can switch off Bluetooth, on Android 11 the Wi-Fi as well, and no rule for device
 * owners forbids only that. So Guppy switches them on again. What was off before stays off.
 */
class Radios(
    private val context: Context,
    private val control: DeviceControl,
    private val scope: CoroutineScope,
    /** Not while an admin is at Android's settings, nor on a teacher tablet. */
    private val isKept: () -> Boolean,
) {
    fun start() {
        context.registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = onChange(intent)
            },
            IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION).apply { addAction(BluetoothAdapter.ACTION_STATE_CHANGED) },
        )
    }

    fun onChange(intent: Intent) {
        // Both also report the state to whoever begins to listen. Only a change counts.
        when (intent.action) {
            WifiManager.WIFI_STATE_CHANGED_ACTION ->
                if (intent.getIntExtra(WifiManager.EXTRA_WIFI_STATE, -1) == WifiManager.WIFI_STATE_DISABLED &&
                    intent.getIntExtra(WifiManager.EXTRA_PREVIOUS_WIFI_STATE, -1) == WifiManager.WIFI_STATE_DISABLING
                ) again("Wi-Fi", control::turnOnWifi)
            BluetoothAdapter.ACTION_STATE_CHANGED ->
                if (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1) == BluetoothAdapter.STATE_OFF) again("Bluetooth", control::turnOnBluetooth)
        }
    }

    private fun again(name: String, turnOn: () -> Unit) {
        if (!isKept()) return
        scope.launch {
            delay(AGAIN_MS) // Android is still busy with switching off
            if (!isKept()) return@launch
            try {
                turnOn()
                Log.i("Guppy", "$name switched on again")
            } catch (e: RuntimeException) {
                Log.w("Guppy", "$name not switched on again: ${e.javaClass.simpleName}")
            }
        }
    }

    private companion object {
        const val AGAIN_MS = 1_000L
    }
}
