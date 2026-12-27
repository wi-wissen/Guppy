package io.github.wi_wissen.goldfish.classroom

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * Proves that the internet block holds, instead of believing what Android says about it: a packet to a public
 * address goes the way of every packet. The block answers it from inside its tunnel. On the real internet nobody
 * answers there, because the address is reserved for documentation (RFC 5737).
 */
object InternetProbe {
    private val ADDRESS = byteArrayOf(198.toByte(), 51, 100, 1)
    private const val PORT = 9
    private const val NONCE = 16
    private const val IN_A_ROW = 5
    private const val PAUSE_MS = 100L
    private const val ANSWER_MS = 200
    private val random = SecureRandom()

    /** True after several packets in a row came through the tunnel, false when [timeoutMs] is over. Blocks. */
    fun await(timeoutMs: Long, probe: () -> Boolean = ::once): Boolean {
        val end = System.nanoTime() + timeoutMs * 1_000_000
        var row = 0
        while (System.nanoTime() < end) {
            row = if (probe()) row + 1 else 0
            if (row == IN_A_ROW) return true
            Thread.sleep(PAUSE_MS)
        }
        return false
    }

    /** A new socket each time, because Android decides about the way when a socket is made. */
    fun once(): Boolean = try {
        DatagramSocket().use { socket ->
            val sent = ByteArray(NONCE).also(random::nextBytes)
            socket.soTimeout = ANSWER_MS
            socket.connect(InetAddress.getByAddress(ADDRESS), PORT)
            socket.send(DatagramPacket(sent, sent.size))
            val answer = DatagramPacket(ByteArray(NONCE + 1), NONCE + 1)
            socket.receive(answer)
            answer.data.copyOf(answer.length).contentEquals(turned(sent))
        }
    } catch (_: IOException) {
        false
    }

    /** What the tunnel sends back for [length] bytes it has read; null for everything that is no probe. */
    fun answer(packet: ByteArray, length: Int): ByteArray? {
        if (length < 28 || packet[0].toInt() ushr 4 != 4 || packet[9].toInt() != 17) return null
        val header = (packet[0].toInt() and 15) * 4
        if (header < 20 || length != header + 8 + NONCE) return null
        val read = ByteBuffer.wrap(packet)
        if (!ADDRESS.contentEquals(packet.copyOfRange(16, 20)) || read.getShort(header + 2).toInt() != PORT) return null
        val result = ByteBuffer.allocate(20 + 8 + NONCE)
        result.put(0x45).put(0).putShort((28 + NONCE).toShort()).putInt(0).put(64).put(17).putShort(0)
        result.put(ADDRESS).put(packet, 12, 4)
        result.putShort(PORT.toShort()).putShort(read.getShort(header)).putShort((8 + NONCE).toShort())
        result.putShort(0) // no checksum, as IPv4 allows
        result.put(turned(packet.copyOfRange(header + 8, length)))
        result.putShort(10, checksum(result.array()))
        return result.array()
    }

    /** Not the same bytes, so an echo service would not pass as the block. */
    private fun turned(bytes: ByteArray) = ByteArray(bytes.size) { (bytes[it].toInt() xor 0x5a).toByte() }

    private fun checksum(header: ByteArray): Short {
        var sum = 0
        for (at in 0 until 20 step 2) sum += (header[at].toInt() and 255 shl 8) + (header[at + 1].toInt() and 255)
        while (sum ushr 16 != 0) sum = (sum and 0xffff) + (sum ushr 16)
        return sum.inv().toShort()
    }
}
