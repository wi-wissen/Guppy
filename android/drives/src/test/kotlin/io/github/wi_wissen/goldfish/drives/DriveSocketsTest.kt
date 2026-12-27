// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import javax.net.SocketFactory

class DriveSocketsTest {
    /** On a tablet they choose the network. One connection beside them would go out over mobile data. */
    @Test
    fun `SMB and WebDAV connect with the sockets of the app`() {
        var asked = 0
        val none = object : SocketFactory() {
            override fun createSocket(): Socket { asked++; throw IOException("none") }
            override fun createSocket(host: String, port: Int): Socket = createSocket()
            override fun createSocket(host: String, port: Int, from: InetAddress?, fromPort: Int): Socket = createSocket()
            override fun createSocket(host: InetAddress, port: Int): Socket = createSocket()
            override fun createSocket(host: InetAddress, port: Int, from: InetAddress?, fromPort: Int): Socket = createSocket()
        }
        ServerSocket(0).use { server ->
            server.soTimeout = 300
            for (scheme in listOf("smb", "dav")) {
                asked = 0
                val drive = Credentials.of("mia", "x".toCharArray(), null, scheme == "smb").use {
                    DriveFactory.network(OkHttpClient.Builder().socketFactory(none).build()).create("$scheme://127.0.0.1:${server.localPort}/a", it)
                }
                assertThrows(DriveException::class.java) { drive.list(DrivePath.ROOT) }
                assertEquals(scheme, true, asked > 0)
            }
            assertThrows(java.net.SocketTimeoutException::class.java) { server.accept() }
        }
    }
}
