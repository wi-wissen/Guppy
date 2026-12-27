package io.github.wi_wissen.goldfish.classroom

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import android.util.Log
import io.github.wi_wissen.goldfish.R
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import kotlin.concurrent.thread

/**
 * "Internet sperren", in a process of its own, so that it stays when the app dies: a VPN that leads nowhere. Nothing leaves the tablet through it. Android starts it as
 * the always-on VPN of the device owner, so nobody is asked and no pupil can end it.
 */
class InternetBlockService : VpnService() {
    private var tunnel: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (tunnel == null) {
            try {
                open()
            } catch (e: RuntimeException) {
                Log.w("Guppy", "internet block refused: ${e.javaClass.simpleName}")
            }
        }
        if (tunnel == null) stopSelf()
        return START_STICKY
    }

    private fun open() {
        val builder = Builder()
            .setSession(getString(R.string.block_internet))
            .addAddress("192.0.2.1", 32) // reserved for documentation, so it is in use nowhere
            .addAddress("2001:db8::1", 128)
            .allowFamily(OsConstants.AF_INET)
            .setBlocking(true)
            .setMetered(false)
        (PublicRoutes.IPV4 + PublicRoutes.IPV6).forEach { builder.addRoute(it.address, it.prefix) }
        val opened = builder.establish() ?: return
        tunnel = opened
        thread(name = "internet-block", isDaemon = true) {
            // Reads and forgets, except for the probes that ask whether the block holds.
            val buffer = ByteArray(32 * 1024)
            try {
                val output = FileOutputStream(opened.fileDescriptor)
                FileInputStream(opened.fileDescriptor).use { input ->
                    while (true) {
                        val length = input.read(buffer)
                        if (length < 0) break
                        InternetProbe.answer(buffer, length)?.let(output::write)
                    }
                }
            } catch (_: IOException) {
                // closed
            }
        }
    }

    override fun onRevoke() = close()

    override fun onDestroy() {
        close()
        super.onDestroy()
    }

    private fun close() {
        try {
            tunnel?.close()
        } catch (_: IOException) {
            // already closed
        }
        tunnel = null
    }
}
