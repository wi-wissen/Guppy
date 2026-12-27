// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import org.apache.sshd.common.FactoryManager
import org.apache.sshd.common.io.IoConnector
import org.apache.sshd.common.io.IoHandler
import org.apache.sshd.common.io.IoServiceFactory
import org.apache.sshd.common.io.IoServiceFactoryFactory
import org.apache.sshd.common.io.nio2.Nio2Connector
import org.apache.sshd.common.io.nio2.Nio2ServiceFactory
import org.apache.sshd.common.util.threads.CloseableExecutorService
import org.apache.sshd.common.util.threads.ThreadUtils
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketOption
import java.net.SocketTimeoutException
import java.net.StandardSocketOptions
import java.nio.ByteBuffer
import java.nio.channels.AsynchronousChannelGroup
import java.nio.channels.AsynchronousSocketChannel
import java.nio.channels.ClosedChannelException
import java.nio.channels.CompletionHandler
import java.nio.channels.InterruptedByTimeoutException
import java.nio.channels.spi.AsynchronousChannelProvider
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/**
 * Lets the SSH library connect with sockets of [sockets]. Its own channels cannot be tied to one of several networks:
 * Android does that with a [Socket] only.
 */
internal class SocketServiceFactoryFactory(private val sockets: SocketFactory) : IoServiceFactoryFactory {
    override fun setExecutorServiceFactory(factory: org.apache.sshd.common.Factory<CloseableExecutorService>?) = Unit

    override fun create(manager: FactoryManager): IoServiceFactory = Service(manager)

    private inner class Service(manager: FactoryManager) : Nio2ServiceFactory(manager, null, null) {
        /** Every connection has one thread that reads, and one more while it writes. */
        private val threads = Executors.newCachedThreadPool { Thread(it, "classroom-socket").apply { isDaemon = true } }
        private val group = AsynchronousChannelGroup.withThreadPool(Executors.newSingleThreadExecutor { Thread(it, "classroom-unused").apply { isDaemon = true } })
        private val resuming = ThreadUtils.newFixedThreadPool("classroom-resume", 1)

        override fun createConnector(handler: IoHandler): IoConnector =
            autowireCreatedService(object : Nio2Connector(this, factoryManager, handler, group, resuming) {
                override fun openAsynchronousSocketChannel(address: SocketAddress, group: AsynchronousChannelGroup): AsynchronousSocketChannel =
                    SocketChannelOver(sockets.createSocket(), threads)
            })

        override fun doCloseImmediately() {
            super.doCloseImmediately()
            group.shutdownNow()
            resuming.shutdownNow()
            threads.shutdownNow()
        }
    }
}

/**
 * [socket] as an asynchronous channel: [threads] wait in place of the system. At most one read and one write at a time,
 * as the library does it. A write has no time limit of its own: the library ends a connection that does not answer,
 * and closing ends every wait.
 */
internal class SocketChannelOver(private val socket: Socket, private val threads: Executor) :
    AsynchronousSocketChannel(AsynchronousChannelProvider.provider()) {

    override fun isOpen(): Boolean = !socket.isClosed
    override fun close() = socket.close()
    override fun getLocalAddress(): SocketAddress? = socket.localSocketAddress
    override fun getRemoteAddress(): SocketAddress? = socket.remoteSocketAddress
    override fun bind(local: SocketAddress?): AsynchronousSocketChannel = apply { socket.bind(local) }
    override fun shutdownInput(): AsynchronousSocketChannel = apply { socket.shutdownInput() }
    override fun shutdownOutput(): AsynchronousSocketChannel = apply { socket.shutdownOutput() }

    override fun supportedOptions(): Set<SocketOption<*>> = OPTIONS

    // One by one: Socket.setOption exists only since Android 13.
    override fun <T : Any?> setOption(name: SocketOption<T>, value: T): AsynchronousSocketChannel = apply {
        when (name) {
            StandardSocketOptions.TCP_NODELAY -> socket.tcpNoDelay = value as Boolean
            StandardSocketOptions.SO_KEEPALIVE -> socket.keepAlive = value as Boolean
            StandardSocketOptions.SO_REUSEADDR -> socket.reuseAddress = value as Boolean
            StandardSocketOptions.SO_RCVBUF -> socket.receiveBufferSize = value as Int
            StandardSocketOptions.SO_SNDBUF -> socket.sendBufferSize = value as Int
            else -> throw UnsupportedOperationException(name.name())
        }
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any?> getOption(name: SocketOption<T>): T = when (name) {
        StandardSocketOptions.TCP_NODELAY -> socket.tcpNoDelay
        StandardSocketOptions.SO_KEEPALIVE -> socket.keepAlive
        StandardSocketOptions.SO_REUSEADDR -> socket.reuseAddress
        StandardSocketOptions.SO_RCVBUF -> socket.receiveBufferSize
        StandardSocketOptions.SO_SNDBUF -> socket.sendBufferSize
        else -> throw UnsupportedOperationException(name.name())
    } as T

    override fun connect(remote: SocketAddress): Future<Void?> = future { connectNow(remote) }

    override fun <A : Any?> connect(remote: SocketAddress, attachment: A, handler: CompletionHandler<Void?, in A>) =
        complete(attachment, handler) { connectNow(remote) }

    private fun connectNow(remote: SocketAddress): Void? {
        socket.connect(remote as InetSocketAddress)
        return null
    }

    override fun read(target: ByteBuffer): Future<Int> = future { readNow(target, 0) }

    override fun <A : Any?> read(target: ByteBuffer, timeout: Long, unit: TimeUnit, attachment: A, handler: CompletionHandler<Int, in A>) =
        complete(attachment, handler) { readNow(target, unit.toMillis(timeout)) }

    private fun readNow(target: ByteBuffer, timeoutMillis: Long): Int {
        if (!target.hasRemaining()) return 0
        socket.soTimeout = timeoutMillis.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        return try {
            if (target.hasArray()) {
                val count = socket.getInputStream().read(target.array(), target.arrayOffset() + target.position(), target.remaining())
                if (count > 0) target.position(target.position() + count)
                count
            } else {
                val bytes = ByteArray(minOf(target.remaining(), 32 * 1024))
                socket.getInputStream().read(bytes).also { if (it > 0) target.put(bytes, 0, it) }
            }
        } catch (_: SocketTimeoutException) {
            throw InterruptedByTimeoutException()
        }
    }

    override fun write(source: ByteBuffer): Future<Int> = future { writeNow(source) }

    override fun <A : Any?> write(source: ByteBuffer, timeout: Long, unit: TimeUnit, attachment: A, handler: CompletionHandler<Int, in A>) =
        complete(attachment, handler) { writeNow(source) }

    private fun writeNow(source: ByteBuffer): Int {
        val count = source.remaining()
        if (source.hasArray()) {
            socket.getOutputStream().write(source.array(), source.arrayOffset() + source.position(), count)
            source.position(source.limit())
        } else {
            socket.getOutputStream().write(ByteArray(count).also(source::get))
        }
        return count
    }

    // Several buffers at once: the library does not use it.
    override fun <A : Any?> read(targets: Array<ByteBuffer>, offset: Int, length: Int, timeout: Long, unit: TimeUnit, attachment: A, handler: CompletionHandler<Long, in A>) =
        throw UnsupportedOperationException()

    override fun <A : Any?> write(sources: Array<ByteBuffer>, offset: Int, length: Int, timeout: Long, unit: TimeUnit, attachment: A, handler: CompletionHandler<Long, in A>) =
        throw UnsupportedOperationException()

    /** Giving up ends the wait, and only closing does that to a socket. */
    private fun <T> future(work: () -> T): Future<T> = object : CompletableFuture<T>() {
        override fun cancel(mayInterrupt: Boolean): Boolean = super.cancel(mayInterrupt).also { if (it) this@SocketChannelOver.close() }
    }.also { result ->
        run({ error -> result.completeExceptionally(error) }) {
            try { result.complete(work()) } catch (error: Throwable) { result.completeExceptionally(error) }
        }
    }

    private fun <T, A> complete(attachment: A, handler: CompletionHandler<T, in A>, work: () -> T) {
        val failed = { error: Throwable -> handler.failed(if (socket.isClosed) ClosedChannelException().initCause(error) else error, attachment) }
        run(failed) {
            val result = try { work() } catch (error: Throwable) { return@run failed(error) }
            handler.completed(result, attachment) // what goes wrong in there is no failure of the channel
        }
    }

    private fun run(failed: (Throwable) -> Unit, work: () -> Unit) {
        try {
            threads.execute(work)
        } catch (error: RejectedExecutionException) {
            failed(ClosedChannelException().initCause(error))
        }
    }

    private companion object {
        val OPTIONS: Set<SocketOption<*>> = setOf(
            StandardSocketOptions.TCP_NODELAY, StandardSocketOptions.SO_KEEPALIVE, StandardSocketOptions.SO_REUSEADDR,
            StandardSocketOptions.SO_RCVBUF, StandardSocketOptions.SO_SNDBUF,
        )
    }
}
