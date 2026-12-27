// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.classroom.DnsMessage.Address
import io.github.wi_wissen.goldfish.classroom.DnsMessage.Pointer
import io.github.wi_wissen.goldfish.classroom.DnsMessage.Question
import io.github.wi_wissen.goldfish.classroom.DnsMessage.Record
import io.github.wi_wissen.goldfish.classroom.DnsMessage.Service
import io.github.wi_wissen.goldfish.classroom.DnsMessage.Text
import org.slf4j.LoggerFactory
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketOption
import java.net.StandardProtocolFamily
import java.net.StandardSocketOptions
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** A device as its announcement describes it. */
internal data class Announced(
    val name: String, val room: String, val seat: String, val boot: String, val address: InetAddress, val port: Int,
)

/**
 * One socket on 224.0.0.251:5353 for all private IPv4 networks of the tablet. Subclasses get what comes in and
 * all timers on one thread ([timer]).
 */
internal abstract class Mdns(name: String, private val loopback: Boolean, private val port: Int = PORT) : AutoCloseable {
    protected val log = LoggerFactory.getLogger(Mdns::class.java)!!
    protected val timer = ScheduledThreadPoolExecutor(1) { Thread(it, name).apply { isDaemon = true } }
        .apply { removeOnCancelPolicy = true; executeExistingDelayedTasksAfterShutdownPolicy = false }
    private var open: Open? = null

    /**
     * Closing wakes the thread that listens and then sends it a signal. If that thread has ended in between, Android
     * takes this for a fault and ends the whole app. So it stays until [closed].
     */
    private class Open(val channel: DatagramChannel) {
        private val closed = CountDownLatch(1)

        /** Only on the timer thread: closing sends the signal to a thread that sends as well. */
        fun close() {
            try {
                channel.close()
            } finally {
                closed.countDown()
            }
        }

        fun listen(receive: (DatagramChannel) -> Unit) {
            Thread({
                try {
                    receive(channel)
                } finally {
                    // Not for ever: what nobody closes sends no signal either.
                    closed.await(STAY_SECONDS, TimeUnit.SECONDS)
                }
            }, "classroom-mdns-in").apply { isDaemon = true; start() }
        }
    }

    private var networks: Map<NetworkInterface, List<Inet4Address>> = emptyMap()

    /** Why nothing can be sent or heard at the moment. Null: it works. */
    @Volatile
    var problem: String? = "not started"
        private set

    protected abstract fun received(message: DnsMessage, from: InetSocketAddress)

    /** The networks are there (again): announce or ask from the start. */
    protected abstract fun restarted()

    fun start() = later(0) { open() }

    /** After a change of the network. */
    fun networkChanged() = later(200) { open() }

    /** Says goodbye and neither hears nor sends anything until [resume]. */
    fun pause() = later(0) {
        paused = true
        try {
            goodbye()
        } finally {
            closeChannel()
        }
    }

    fun resume() = later(0) {
        paused = false
        open()
    }

    private var paused = false

    protected fun later(millis: Long, block: () -> Unit) {
        try {
            timer.schedule({
                try {
                    block()
                } catch (error: Throwable) { // the timer would swallow it, and nobody would be found
                    log.error("mDNS", error)
                }
            }, millis, TimeUnit.MILLISECONDS)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // Closed meanwhile.
        }
    }

    private fun open() {
        closeChannel()
        if (paused) return
        val found = privateNetworks()
        if (found.isEmpty()) return failed("no network")
        val new = DatagramChannel.open(StandardProtocolFamily.INET)
        try {
            new.setOption(StandardSocketOptions.SO_REUSEADDR, true)
            // Beside another mDNS service of the system.
            // By its name: the constant exists only from Android 13 on.
            @Suppress("UNCHECKED_CAST")
            (new.supportedOptions().find { it.name() == "SO_REUSEPORT" } as SocketOption<Boolean>?)?.let { new.setOption(it, true) }
            new.setOption(StandardSocketOptions.IP_MULTICAST_TTL, 255)
            // A whole school answers in the same moment; the system gives what it allows.
            new.setOption(StandardSocketOptions.SO_RCVBUF, 1 shl 20)
            new.setOption(StandardSocketOptions.IP_MULTICAST_LOOP, true)
            // Without an address Android takes the one of IPv6, which a channel for IPv4 refuses.
            new.bind(InetSocketAddress(ANY, port))
            networks = found.filter { (network, _) ->
                try { new.join(GROUP, network); true } catch (error: IOException) { log.info("mDNS on {}: {}", network.name, error.message); false }
            }
            if (networks.isEmpty()) throw IOException("no network takes the group")
        } catch (error: Throwable) { // also what this system does not have at all
            new.close()
            return failed(error.toString())
        }
        problem = null
        open = Open(new).also { it.listen(::receive) }
        restarted()
    }

    /** Every retry would fill the log, so only a new reason is written down. */
    private fun failed(reason: String) {
        if (reason != problem) log.warn("mDNS does not work: {}", reason)
        problem = reason
        later(RETRY_MILLIS) { if (open == null) open() }
    }

    private fun privateNetworks(): Map<NetworkInterface, List<Inet4Address>> = try {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { it.isUp && (loopback || it.supportsMulticast()) && !it.isPointToPoint && (loopback == it.isLoopback) }
            .associateWith { network -> network.inetAddresses.asSequence().filterIsInstance<Inet4Address>().filter(PupilSsh::isPrivate).toList() }
            .filterValues { it.isNotEmpty() }
    } catch (_: IOException) {
        emptyMap()
    }

    /** Bounded: packets wait in the socket's buffer, and at most [MAX_WAITING] for the timer thread. */
    private fun receive(channel: DatagramChannel) {
        val buffer = ByteBuffer.allocate(MAX_PACKET)
        while (true) {
            buffer.clear()
            val from = try {
                channel.receive(buffer) as? InetSocketAddress ?: continue
            } catch (_: IOException) {
                return
            }
            if (!PupilSsh.isPrivate(from.address) || timer.queue.size > MAX_WAITING) continue
            val message = DnsMessage.decode(buffer.array(), buffer.position()) ?: continue
            // Answers come from the port of mDNS, or they are not from a responder.
            if (message.response && from.port != PORT) continue
            later(0) { if (open?.channel === channel) received(message, from) }
        }
    }

    /** The addresses of the tablet in the network [message] goes to are filled in by [build]. */
    protected fun send(to: InetSocketAddress = EVERYONE, build: (List<Inet4Address>) -> DnsMessage) {
        val channel = open?.channel ?: return
        for ((network, addresses) in networks) {
            try {
                channel.setOption(StandardSocketOptions.IP_MULTICAST_IF, network)
                channel.send(ByteBuffer.wrap(build(addresses).encode()), to)
            } catch (error: IOException) {
                log.debug("mDNS on {}: {}", network.name, error.message)
            }
            if (to !== EVERYONE) return
        }
    }

    protected fun isOwn(address: InetAddress): Boolean = networks.values.any { address in it }

    private fun closeChannel() {
        open?.close()
        open = null
    }

    override fun close() {
        try {
            timer.submit {
                try {
                    goodbye() // a courtesy
                } finally {
                    closeChannel()
                    timer.shutdown() // not "now": the interruption would close the channel under a thread that sends
                }
            }.get(2, TimeUnit.SECONDS)
        } catch (_: Exception) {
            // Closed before, or it takes longer and ends by itself.
        }
    }

    protected open fun goodbye() = Unit

    companion object {
        const val PORT = 5353
        private const val MAX_PACKET = 9000
        private const val MAX_WAITING = 2000
        private const val RETRY_MILLIS = 5000L
        private const val STAY_SECONDS = 10L
        private val GROUP: InetAddress = InetAddress.getByAddress(byteArrayOf(224.toByte(), 0, 0, 251.toByte()))
        private val ANY: InetAddress = InetAddress.getByAddress(ByteArray(4))
        val EVERYONE = InetSocketAddress(GROUP, PORT)
        val SERVICE = listOf("_goldfish-classroom", "_tcp", "local")
        val ALL_SERVICES = listOf("_services", "_dns-sd", "_udp", "local")

        fun same(a: List<String>, b: List<String>): Boolean =
            a.size == b.size && a.indices.all { a[it].equals(b[it], ignoreCase = true) }
    }
}

/** Announces a pupil device: service type _goldfish-classroom._tcp, TXT room, seat, boot, v=1. */
internal class Announcer(
    name: String, room: String, seat: String, boot: String, private val port: Int, loopback: Boolean = false,
) : Mdns("classroom-announcer", loopback) {
    private val instance = listOf(name) + SERVICE
    private val host = listOf(name, "local")
    private val text = Text(linkedMapOf("room" to room, "seat" to seat, "boot" to boot, "v" to "1"))

    /** True once the name is ours. */
    private var established = false
    private var round = 0
    private var lastSent = 0L

    /** Askers that said that more known answers follow, and whether ours was among them. */
    private val waiting = HashMap<InetAddress, Boolean>()

    private fun pointer(ttl: Int) = Record(SERVICE, DnsMessage.PTR, Pointer(instance), ttl)
    private fun service(ttl: Int) = Record(instance, DnsMessage.SRV, Service(port, host), ttl, flush = true)
    private fun text(ttl: Int) = Record(instance, DnsMessage.TXT, text, ttl, flush = true)
    private fun addresses(all: List<Inet4Address>, ttl: Int) = all.map { Record(host, DnsMessage.A, Address(it), ttl, flush = true) }

    private fun announcement(all: List<Inet4Address>, factor: Int = 1) = DnsMessage(
        response = true, answers = listOf(pointer(LONG * factor), service(SHORT * factor), text(LONG * factor)) + addresses(all, SHORT * factor),
    )

    override fun restarted() {
        established = false
        probe(++round, 0)
    }

    /** Asks three times whether somebody has the name, then announces it twice (RFC 6762, 8). */
    private fun probe(round: Int, step: Int) {
        if (round != this.round) return
        when {
            step < 3 -> {
                send { all -> DnsMessage(questions = listOf(Question(instance, DnsMessage.ANY, step == 0)), authorities = listOf(service(SHORT)) + addresses(all, SHORT)) }
                later(250) { probe(round, step + 1) }
            }
            else -> {
                established = true
                announce()
                later(1000) { if (round == this.round) announce() }
            }
        }
    }

    private fun announce() {
        lastSent = System.nanoTime()
        send { announcement(it) }
    }

    override fun received(message: DnsMessage, from: InetSocketAddress) {
        if (message.response) conflict(message, from) else if (established) answer(message, from)
    }

    /** Another device has the name: as Goldfish OS, try again later with the same name, the one in the certificate. */
    private fun conflict(message: DnsMessage, from: InetSocketAddress) {
        if (isOwn(from.address)) return
        val taken = (message.answers + message.additionals).any {
            it.ttl > 0 && it.data is Service && same(it.name, instance) && !same(it.data.host, host)
        } || !established && message.answers.any { it.ttl > 0 && it.data is Service && same(it.name, instance) }
        if (!taken) return
        log.info("mDNS: another device has this name; trying again")
        established = false
        val now = ++round
        later(CONFLICT_MILLIS) { probe(now, 0) }
    }

    private fun answer(message: DnsMessage, from: InetSocketAddress) {
        if (from.address in waiting) {
            if (known(message)) waiting[from.address] = true
            if (message.questions.isEmpty()) return
        }
        if (message.more && !known(message) && waiting.size < 64 && from.address !in waiting) {
            waiting[from.address] = false
            later(MORE_MILLIS) { if (waiting.remove(from.address) == false && established) reply(message, from) }
            return
        }
        reply(message, from)
    }

    private fun reply(message: DnsMessage, from: InetSocketAddress) {
        val answers = LinkedHashSet<Int>()
        for (question in message.questions.take(MAX_QUESTIONS)) {
            fun asked(type: Int) = question.type == type || question.type == DnsMessage.ANY
            when {
                same(question.name, SERVICE) && asked(DnsMessage.PTR) -> if (!known(message)) answers += DnsMessage.PTR
                same(question.name, ALL_SERVICES) && asked(DnsMessage.PTR) -> answers += DnsMessage.ANY
                same(question.name, instance) -> {
                    if (asked(DnsMessage.SRV)) answers += DnsMessage.SRV
                    if (asked(DnsMessage.TXT)) answers += DnsMessage.TXT
                }
                same(question.name, host) && asked(DnsMessage.A) -> answers += DnsMessage.A
            }
        }
        if (answers.isEmpty()) return
        val legacy = from.port != PORT
        val unicast = legacy || message.questions.all { it.unicast }
        fun build(all: List<Inet4Address>): DnsMessage {
            val ttl = if (legacy) 10 else SHORT
            val records = linkedMapOf(
                DnsMessage.PTR to listOf(pointer(if (legacy) 10 else LONG)),
                DnsMessage.SRV to listOf(service(ttl)),
                DnsMessage.TXT to listOf(text(if (legacy) 10 else LONG)),
                DnsMessage.A to addresses(all, ttl),
            )
            val chosen = records.filterKeys { it in answers }.values.flatten() +
                if (DnsMessage.ANY in answers) listOf(Record(ALL_SERVICES, DnsMessage.PTR, Pointer(SERVICE), ttl)) else emptyList()
            val rest = records.filterKeys { it !in answers && (it != DnsMessage.PTR) && answers.any { a -> a != DnsMessage.ANY && a != DnsMessage.A } }.values.flatten()
            fun plain(list: List<Record>) = if (legacy) list.map { Record(it.name, it.type, it.data, it.ttl) } else list
            return DnsMessage(if (legacy) message.id else 0, true, if (legacy) message.questions.take(1) else emptyList(), plain(chosen), additionals = plain(rest))
        }
        // Many devices answer the question for all: not all in the same moment.
        later(if (DnsMessage.PTR in answers) (20L..120L).random() else 0) {
            if (!established) return@later
            if (unicast) {
                send(from, ::build)
            } else if (System.nanoTime() - lastSent > 1_000_000_000L || DnsMessage.PTR !in answers) {
                // The same announcement at most once a second.
                if (DnsMessage.PTR in answers) lastSent = System.nanoTime()
                send(build = ::build)
            }
        }
    }

    /** The asker knows our pointer already (known-answer suppression). */
    private fun known(message: DnsMessage) = message.answers.any {
        it.data is Pointer && same(it.name, SERVICE) && same(it.data.target, instance) && it.ttl >= LONG / 2
    }

    override fun goodbye() {
        if (established) send { announcement(it, factor = 0) }
        established = false
    }

    private companion object {
        const val LONG = 4500
        const val SHORT = 120
        const val CONFLICT_MILLIS = 10_000L
        const val MORE_MILLIS = 450L
        const val MAX_QUESTIONS = 32
    }
}

/** A service as it is announced: its name, TXT record, address and port. */
internal data class Found(val name: String, val text: Map<String, String>, val address: InetAddress, val port: Int)

/** Finds the pupil devices. The callbacks come on one background thread. */
internal fun Finder(found: (Announced) -> Unit, lost: (String) -> Unit, loopback: Boolean = false): ServiceFinder =
    ServiceFinder(Mdns.SERVICE, DEVICE_NAME::matches, { service ->
        val room = service.text["room"].orEmpty().lowercase()
        val seat = service.text["seat"].orEmpty().lowercase()
        if (SHORT_NAME.matches(room) && SHORT_NAME.matches(seat)) {
            found(Announced(service.name, room, seat, cleanText(service.text["boot"], 32), service.address, service.port))
        }
    }, lost, loopback)

/** Finds the services of the type [type] whose names [accept] takes. */
internal class ServiceFinder(
    private val type: List<String>, private val accept: (String) -> Boolean, private val found: (Found) -> Unit,
    private val lost: (String) -> Unit, loopback: Boolean = false,
) : Mdns("classroom-finder", loopback) {
    private class Entry {
        var seen = false
        var expires = 0L
        var service: Service? = null
        var text: Text? = null
        var asked = 0
        var reported: Found? = null
        /** The next complete description is reported, also without a change. */
        var wanted = false
    }

    private class Host(val address: Inet4Address, val at: Long)

    private val entries = LinkedHashMap<String, Entry>()
    private val hosts = LinkedHashMap<String, Host>()
    private var round = 0

    override fun restarted() {
        ask(++round, 1000)
    }

    /**
     * Asks for all devices: at once, then after 1, 2, 4 … seconds, at last every 30 minutes, and says which ones it
     * knows: only the others answer. When a whole school answers at once, some answers get lost.
     */
    private fun ask(round: Int, next: Long) {
        if (round != this.round) return
        expire()
        val now = now()
        val known = entries.filterValues { it.seen && it.reported != null && it.expires - now > LONG / 2 }
            .map { (name, entry) -> Record(type, DnsMessage.PTR, Pointer(listOf(name) + type), (entry.expires - now).toInt()) }
            .chunked(MAX_KNOWN)
        send { DnsMessage(questions = listOf(Question(type, DnsMessage.PTR)), answers = known.firstOrNull().orEmpty(), more = known.size > 1) }
        for (index in 1 until known.size) send { DnsMessage(answers = known[index], more = index < known.size - 1) }
        later(next) { ask(round, minOf(next * 2, MAX_INTERVAL)) }
    }

    private fun expire() {
        val now = now()
        val gone = entries.filterValues { it.seen && it.expires <= now }.keys.toList()
        gone.forEach(::remove)
        hosts.entries.removeIf { now - it.value.at > LONG }
    }

    private fun remove(name: String) {
        if (entries.remove(name)?.reported != null) lost(name)
    }

    /** Asks for one device again; [found] is called with the answer, also when nothing has changed. */
    fun resolve(name: String) = later(0) {
        val entry = entries[name] ?: if (entries.size < MAX_DEVICES) Entry().also { entries[name] = it } else return@later
        entry.wanted = true
        entry.asked = 0
        details(name, entry)
    }

    private fun details(name: String, entry: Entry) {
        if (entry.asked++ >= 3) return
        val questions = arrayListOf(Question(listOf(name) + type, DnsMessage.SRV), Question(listOf(name) + type, DnsMessage.TXT))
        entry.service?.let { questions += Question(it.host, DnsMessage.A) }
        send { DnsMessage(questions = questions) }
        later(1000) { if (entries[name] === entry && (entry.wanted || entry.reported == null)) details(name, entry) }
    }

    override fun received(message: DnsMessage, from: InetSocketAddress) {
        if (!message.response) return
        val records = message.answers + message.additionals
        val touched = LinkedHashSet<String>()
        for (record in records) when (val data = record.data) {
            is Pointer -> if (same(record.name, type)) {
                val name = deviceName(data.target) ?: continue
                if (record.ttl == 0) {
                    remove(name)
                } else {
                    val entry = entries[name] ?: if (entries.size < MAX_DEVICES) Entry().also { entries[name] = it } else continue
                    entry.seen = true
                    entry.expires = now() + minOf(record.ttl, LONG)
                    touched += name
                }
            }
            is Service -> deviceName(record.name)?.let { name ->
                val entry = entries[name]
                if (entry != null && record.ttl > 0) { entry.service = data; touched += name }
            }
            is Text -> deviceName(record.name)?.let { name ->
                val entry = entries[name]
                if (entry != null && record.ttl > 0) { entry.text = data; touched += name }
            }
            is Address -> if (record.ttl > 0 && PupilSsh.isPrivate(data.address)) {
                val host = record.name.joinToString(".").lowercase()
                val known = hosts[host]
                // Of several addresses the one that answered itself.
                if (known == null || known.address != data.address && (data.address == from.address || known.address != from.address)) {
                    if (hosts.size < MAX_DEVICES || known != null) hosts[host] = Host(data.address, now())
                } else {
                    hosts[host] = Host(known.address, now())
                }
                entries.filterValues { it.service?.host?.joinToString(".")?.lowercase() == host }.keys.let(touched::addAll)
            }
        }
        for (name in touched) report(name)
    }

    private fun report(name: String) {
        val entry = entries[name] ?: return
        val service = entry.service
        val text = entry.text?.entries
        val address = service?.let { hosts[it.host.joinToString(".").lowercase()]?.address }
        if (service == null || text == null || address == null) {
            if (entry.asked == 0) details(name, entry)
            return
        }
        if (service.port !in 1..65535) return
        val device = Found(name, text, address, service.port)
        if (device == entry.reported && !entry.wanted) return
        entry.reported = device
        entry.wanted = false
        found(device)
    }

    /** The name if [instance] is one of this service type that counts. */
    private fun deviceName(instance: List<String>): String? =
        instance.firstOrNull()?.takeIf { instance.size == type.size + 1 && same(instance.drop(1), type) && accept(it) }

    private fun now() = System.nanoTime() / 1_000_000_000L

    private companion object {
        const val LONG = 4500
        const val MAX_DEVICES = 2000
        /** In one message, which then fits into one packet. */
        const val MAX_KNOWN = 35
        const val MAX_INTERVAL = 30 * 60 * 1000L
    }
}
