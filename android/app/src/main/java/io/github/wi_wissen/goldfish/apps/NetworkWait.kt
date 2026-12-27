package io.github.wi_wissen.goldfish.apps

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** Waits until the tablet is on the internet. */
fun interface NetworkGate {
    suspend fun await()
}

class NetworkWait(private val context: Context) : NetworkGate {
    override suspend fun await() = suspendCancellableCoroutine { waiting ->
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val done = AtomicBoolean(false)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (!done.compareAndSet(false, true)) return
                manager.unregisterNetworkCallback(this)
                waiting.resume(Unit)
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            .build()
        manager.registerNetworkCallback(request, callback)
        waiting.invokeOnCancellation {
            if (done.compareAndSet(false, true)) manager.unregisterNetworkCallback(callback)
        }
    }
}
