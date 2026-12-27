package io.github.wi_wissen.goldfish.apps

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Waits until the tablet is on the internet. */
fun interface NetworkGate {
    suspend fun await()
}

class NetworkWait(private val context: Context) : NetworkGate {
    override suspend fun await() = networks().awaitSteady()

    /** The networks with internet, Android has checked them. */
    private fun networks(): Flow<Set<Network>> = callbackFlow {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            private val now = mutableSetOf<Network>()

            override fun onAvailable(network: Network) {
                now += network
                trySend(now.toSet())
            }

            override fun onLost(network: Network) {
                now -= network
                trySend(now.toSet())
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            .build()
        manager.registerNetworkCallback(request, callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }

    companion object {
        private const val STEADY_MS = 5_000L
        private const val LONGEST_MS = 30_000L

        /**
         * Until there is a network and it has stayed the same for a moment: right after the setup the tablet changes to
         * the Wi-Fi of the school. A network that never rests must do as it is.
         */
        @OptIn(FlowPreview::class)
        suspend fun <T> Flow<Set<T>>.awaitSteady() {
            first { it.isNotEmpty() }
            withTimeoutOrNull(LONGEST_MS) { debounce(STEADY_MS).first { it.isNotEmpty() } }
        }
    }
}
