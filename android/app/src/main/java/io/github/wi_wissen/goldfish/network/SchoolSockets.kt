package io.github.wi_wissen.goldfish.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketException
import java.net.UnknownHostException
import javax.net.SocketFactory

/** One network of the tablet. [local]: Wi-Fi or Ethernet. [preferred]: Android sends everything there by itself. */
class Way<T>(val network: T, val addresses: List<Pair<InetAddress, Int>>, val local: Boolean, val preferred: Boolean)

/**
 * Which network leads to [target], or null to leave it to Android. Only for private addresses: the internet is
 * Android's business.
 */
fun <T> List<Way<T>>.towards(target: InetAddress): T? {
    if (!target.isPrivate()) return null
    val beside = filter { way -> way.addresses.any { (address, prefix) -> target.isIn(address, prefix) } }
    // Not beside us, but in another part of the school: the router of the Wi-Fi knows the way, no mobile network does.
    val candidates = beside.ifEmpty { filter { it.local } }
    if (candidates.any { it.preferred }) return null
    return (candidates.firstOrNull { it.local } ?: candidates.firstOrNull())?.network
}

private fun InetAddress.isPrivate() =
    isSiteLocalAddress || isLinkLocalAddress || this is Inet6Address && address[0].toInt() and 0xfe == 0xfc

private fun InetAddress.isIn(other: InetAddress, prefix: Int): Boolean {
    val mine = address
    val theirs = other.address
    if (mine.size != theirs.size) return false
    return (0 until prefix.coerceIn(0, mine.size * 8)).all { bit ->
        val mask = 0x80 ushr (bit % 8)
        mine[bit / 8].toInt() and mask == theirs[bit / 8].toInt() and mask
    }
}

/**
 * Connections into the network of the school. When its Wi-Fi has no internet, Android prefers mobile data and sends
 * everything there, also what is for a computer next door. These sockets choose the network by the address.
 */
class SchoolSockets(context: Context) : SocketFactory() {
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    /** What the network of a school can be. Only a test changes it: in the emulator that one is mobile. */
    internal var transports = listOf(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_ETHERNET)

    @Suppress("DEPRECATION") // the alternative is a callback that lives as long as the app
    private fun ways(): List<Way<Network>> {
        val preferred = connectivity.activeNetwork
        return connectivity.allNetworks.mapNotNull { network ->
            val can = connectivity.getNetworkCapabilities(network) ?: return@mapNotNull null
            if (can.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
            val name = connectivity.getLinkProperties(network)?.interfaceName ?: return@mapNotNull null
            val addresses = try {
                NetworkInterface.getByName(name)?.interfaceAddresses.orEmpty().map { it.address to it.networkPrefixLength.toInt() }
            } catch (_: SocketException) {
                emptyList()
            }
            val local = transports.any(can::hasTransport)
            Way(network, addresses, local, network == preferred)
        }
    }

    private fun choose(socket: Socket, target: InetAddress) {
        val network = ways().towards(target) ?: return
        try {
            network.bindSocket(socket)
        } catch (e: IOException) {
            Log.w("Guppy", "no connection of its own for the school network: ${e.message}") // then as Android wants it
        }
    }

    /**
     * The addresses of a server from the school's configuration. Its name is often known in the network of the school
     * only, so that one is asked first when Android would ask another.
     */
    fun lookup(host: String): List<InetAddress> = ways().filter { it.local && !it.preferred }.firstNotNullOfOrNull { way ->
        try { way.network.getAllByName(host).toList() } catch (_: UnknownHostException) { null }
    } ?: InetAddress.getAllByName(host).toList()

    private inner class Choosing : Socket(Proxy.NO_PROXY) {
        override fun connect(endpoint: SocketAddress, timeout: Int) {
            (endpoint as? InetSocketAddress)?.address?.let { choose(this, it) }
            super.connect(endpoint, timeout)
        }
    }

    override fun createSocket(): Socket = Choosing()

    override fun createSocket(host: String, port: Int): Socket = createSocket(lookup(host).first(), port)
    override fun createSocket(host: String, port: Int, localHost: InetAddress?, localPort: Int): Socket =
        createSocket(lookup(host).first(), port, localHost, localPort)
    override fun createSocket(host: InetAddress, port: Int): Socket = createSocket(host, port, null, 0)
    override fun createSocket(host: InetAddress, port: Int, localHost: InetAddress?, localPort: Int): Socket {
        val socket = createSocket()
        try {
            if (localHost != null || localPort != 0) socket.bind(InetSocketAddress(localHost, localPort))
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        } catch (e: IOException) {
            socket.close()
            throw e
        }
        return socket
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
    }
}
