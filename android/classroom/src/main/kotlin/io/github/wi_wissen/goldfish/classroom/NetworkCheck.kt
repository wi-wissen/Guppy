// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.classroom.DnsMessage.Question
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Can devices of the classroom find each other from here? Sends a question the way the announcement and the search
 * do, and hears itself. What the network does with it on the way to the others, only a second device can tell.
 */
public object NetworkCheck {
    /** Null: it works. Otherwise the cause, short and technical. Waits up to [timeoutMillis]. */
    public fun run(timeoutMillis: Long = 4_000): String? = run(timeoutMillis, false, Mdns.PORT)

    /** Another [port] is for tests: nothing arrives there. */
    internal fun run(timeoutMillis: Long, loopback: Boolean, port: Int): String? = Echo(loopback, port).use { echo ->
        echo.start()
        if (echo.heard.await(timeoutMillis, TimeUnit.MILLISECONDS)) null else echo.problem ?: "nothing heard"
    }

    private class Echo(loopback: Boolean, port: Int) : Mdns("classroom-check", loopback, port) {
        val heard = CountDownLatch(1)
        private val name = listOf("check-" + UUID.randomUUID().toString().take(8), "local")

        override fun restarted() {
            send { DnsMessage(questions = listOf(Question(name, DnsMessage.ANY))) }
            later(1_000) { if (heard.count > 0) restarted() } // the first one can get lost
        }

        override fun received(message: DnsMessage, from: InetSocketAddress) {
            if (message.questions.any { same(it.name, name) }) heard.countDown()
        }
    }
}
