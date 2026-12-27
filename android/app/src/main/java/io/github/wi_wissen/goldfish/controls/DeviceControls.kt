package io.github.wi_wissen.goldfish.controls

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.wi_wissen.goldfish.admin.DeviceControl
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** What a person finds in Android's quick settings, as far as it is theirs to set. */
data class ControlsState(
    /** 0 to [soundSteps]; null where the volume is fixed. */
    val sound: Int? = null,
    val soundSteps: Int = 15,
    /** 0 to 1 as the eye sees it. */
    val brightness: Float = 0.5f,
    /** The picture turns with the tablet; null: this app may not change it. */
    val rotates: Boolean? = null,
    /** Null: no Wi-Fi. */
    val wifi: Wifi? = null,
    /** Percent, null if Android does not tell. */
    val battery: Int? = null,
    val charging: Boolean = false,
) {
    enum class Wifi { INTERNET, NO_INTERNET }
}

/**
 * Volume, brightness and rotation for everybody, because Android's quick settings are closed on pupil tablets. The
 * Wi-Fi and the battery are only shown.
 */
class DeviceControls(private val context: Context, private val control: DeviceControl) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val networks = context.getSystemService(ConnectivityManager::class.java)
    private val resolver = context.contentResolver

    /** Follows the volume keys and everything else that changes these while somebody looks. */
    val state: Flow<ControlsState> = callbackFlow {
        var wifi: ControlsState.Wifi? = null
        fun send() {
            trySend(read(wifi))
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = send()
        }
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) = send()
        }
        val onNetwork = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val works = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                wifi = if (works) ControlsState.Wifi.INTERNET else ControlsState.Wifi.NO_INTERNET
                send()
            }

            override fun onLost(network: Network) {
                wifi = null
                send()
            }
        }
        val events = IntentFilter(VOLUME_CHANGED).apply { addAction(Intent.ACTION_BATTERY_CHANGED) }
        ContextCompat.registerReceiver(context, receiver, events, ContextCompat.RECEIVER_NOT_EXPORTED)
        listOf(Settings.System.SCREEN_BRIGHTNESS, Settings.System.ACCELEROMETER_ROTATION).forEach {
            resolver.registerContentObserver(Settings.System.getUriFor(it), false, observer)
        }
        networks.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), onNetwork)
        send()
        awaitClose {
            context.unregisterReceiver(receiver)
            resolver.unregisterContentObserver(observer)
            networks.unregisterNetworkCallback(onNetwork)
        }
    }.conflate()

    private fun read(wifi: ControlsState.Wifi?): ControlsState {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 0) ?: 0
        return ControlsState(
            sound = if (audio.isVolumeFixed) null else audio.getStreamVolume(AudioManager.STREAM_MUSIC),
            soundSteps = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
            brightness = seen(Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128)),
            rotates = if (Settings.System.canWrite(context)) isRotating() else null,
            wifi = wifi,
            battery = if (battery == null || scale <= 0) null else battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale,
            charging = battery != null && battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
        )
    }

    private fun isRotating() = Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 1

    /** Music, films and sounds of apps, the same as the volume keys. */
    fun setSound(step: Int) = attempt("volume") { audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0) }

    /** Where Android adapts the brightness to the light, this shifts it, as Android's own slider does. */
    fun setBrightness(seen: Float) = attempt("brightness") { control.setBrightnessValue(value(seen)) }

    fun setRotates(on: Boolean) = attempt("rotation") {
        Settings.System.putInt(resolver, Settings.System.ACCELEROMETER_ROTATION, if (on) 1 else 0)
    }

    /** For the next person. The reset itself takes care of volume and brightness. */
    fun forget() {
        if (Settings.System.canWrite(context) && !isRotating()) setRotates(true)
    }

    private fun attempt(name: String, action: () -> Unit) {
        try {
            action()
        } catch (e: RuntimeException) {
            Log.w("Guppy", "$name not changed: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        private const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        private const val DARKEST = 2
        private const val BRIGHTEST = 255

        /** The eye tells dark shades apart better: half the way on the slider is a quarter of the light. */
        fun value(seen: Float): Int = (DARKEST + seen.coerceIn(0f, 1f).let { it * it } * (BRIGHTEST - DARKEST)).roundToInt()

        fun seen(value: Int): Float = sqrt((value - DARKEST).coerceIn(0, BRIGHTEST - DARKEST).toFloat() / (BRIGHTEST - DARKEST))
    }
}
