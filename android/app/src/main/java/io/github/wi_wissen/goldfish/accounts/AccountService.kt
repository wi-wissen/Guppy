package io.github.wi_wissen.goldfish.accounts

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.util.Log
import io.github.wi_wissen.goldfish.graph
import java.io.IOException
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking

/**
 * The line between the Guppy of the shared account and that of a further one. The permission
 * BIND_DEVICE_ADMIN lets only Android bind it, and Android does so only for the same app with the same mark.
 */
class AccountService : Service() {
    override fun onBind(intent: Intent): IBinder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (reply == null) return super.onTransact(code, data, reply, flags)
            when (code) {
                PASSWORD -> {
                    val done = graph.ownAccount.setFirstPassword(data.readString().orEmpty())
                    reply.writeNoException()
                    reply.writeInt(if (done) 1 else 0)
                }
                HANDOUT -> {
                    val handout = graph.accounts.handout(data.readLong())
                    reply.writeNoException()
                    if (handout != null) send(handout, reply)
                }
                BRING_BACK -> {
                    val done = runBlocking { graph.accounts.bringBack(data.readLong(), graph.scope) }
                    reply.writeNoException()
                    reply.writeInt(if (done) 1 else 0)
                }
                else -> return super.onTransact(code, data, reply, flags)
            }
            return true
        }
    }

    /** A picture is too large for one answer. */
    private fun send(handout: Handout, reply: Parcel) {
        val (read, write) = ParcelFileDescriptor.createPipe()
        read.use { reply.writeFileDescriptor(it.fileDescriptor) }
        thread(name = "handout") {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(write).use(handout::write)
            } catch (e: IOException) {
                Log.w("Guppy", "settings not handed out: ${e.javaClass.simpleName}")
            }
        }
    }

    companion object {
        const val PASSWORD = IBinder.FIRST_CALL_TRANSACTION
        const val HANDOUT = IBinder.FIRST_CALL_TRANSACTION + 1
        const val BRING_BACK = IBinder.FIRST_CALL_TRANSACTION + 2
    }
}
