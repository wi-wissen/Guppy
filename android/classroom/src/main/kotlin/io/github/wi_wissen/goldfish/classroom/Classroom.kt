// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.Versions
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.slf4j.LoggerFactory

/**
 * The teacher side: the devices of a room with their pictures and signs, the switches for one device or the room,
 * the large view and the own screen on the devices. The rules are those of the app Klassenraum
 * (goldfish-classroom, goldfish_classroom_room.py, goldfish_classroom_show_app.py).
 */
public class Classroom(
    private val settings: ClassroomSettings,
    private val jpeg: JpegCodec,
    /** Makes the connections to the devices: on a tablet with several networks they have to go into the right one. */
    sockets: SocketFactory? = null,
) : AutoCloseable {
    internal constructor(settings: ClassroomSettings, jpeg: JpegCodec, loopback: Boolean, settleMillis: Long) : this(settings, jpeg) {
        this.loopback = loopback
        this.settleMillis = settleMillis
    }

    private val log = LoggerFactory.getLogger(Classroom::class.java)
    private var loopback = false
    private var settleMillis = 4000L
    private val ssh = TeacherSsh(settings.permission, sockets)

    /** Everything about the room happens on this one thread. */
    private val loop = ScheduledThreadPoolExecutor(1) { Thread(it, "classroom").apply { isDaemon = true } }
        .apply { removeOnCancelPolicy = true; executeExistingDelayedTasksAfterShutdownPolicy = false }
    private val connecting = Semaphore(8)
    private lateinit var finder: ServiceFinder

    private val mutableState = MutableStateFlow(
        ClassroomState(settings.room, rooms(settings.rooms + settings.room), webfilter = settings.webfilter, known = settings.known),
    )
    private val mutableEvents = MutableSharedFlow<ClassroomEvent>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    public val state: StateFlow<ClassroomState> = mutableState.asStateFlow()
    private val mutableIcons = MutableStateFlow<Map<String, IntArray>>(emptyMap())

    /** Icons by package or address, [KIOSK_ICON_SIZE] squared pixels (ARGB): see [askKioskIcons]. */
    public val kioskIcons: StateFlow<Map<String, IntArray>> = mutableIcons.asStateFlow()
    public val events: SharedFlow<ClassroomEvent> = mutableEvents.asSharedFlow()

    /** Shows this tablet's screen on the devices. */
    public val show: ScreenShow = ScreenShow(this, jpeg, settings.ownName)

    // Only on the loop.
    private var room = settings.room
    private var rooms = rooms(settings.rooms + settings.room)
    private val seen = LinkedHashMap<String, Announced>()
    internal val devices = LinkedHashMap<String, Device>()
    private val flags = HashMap<String, HashMap<RoomSwitch, Boolean>>()
    /** Switches of a room that only show what the devices had, until one is used. */
    private val adoptedFlags = HashMap<String, HashSet<RoomSwitch>>()
    private val roomKiosk = HashMap<String, KioskWish>()
    private val touched = HashSet<String>()

    /** Switched off here, and the device has not said yet that it is off: it may be asleep. By name, so a change of the room keeps it. */
    private val lifting = HashMap<String, HashSet<RoomSwitch>>()

    /**
     * Switched on here while the device was away. If it already has that, and a colleague who had switched it off
     * meanwhile connects a moment later, it would end up free: so it is put back once, see [insist].
     */
    private val insisting = HashMap<String, HashSet<RoomSwitch>>()

    /** The same for a restriction to apps that was ended here. */
    private val endingKiosk = HashSet<String>()
    private var webfilter = settings.webfilter
    private val known = LinkedHashMap<String, KnownDevice>()
    private val views = LinkedHashSet<RemoteView>()
    private var settled = false
    private var overview = true
    private var ended = false
    private var publishDue = false

    public fun start() {
        post {
            settings.known.filter(::usable).forEach { known[it.name] = it }
            addAbsent()
            finder = Finder({ device -> post { found(device) } }, { name -> post { lost(name) } }, loopback)
            finder.start()
            after(settleMillis) { settled = true; adopt(room) }
            (settings.permission as? TeacherPermission.WithCertificate)?.let {
                after(Duration.between(Instant.now(), it.validUntil).toMillis().coerceAtLeast(0), ::end)
            }
        }
    }

    override fun close() {
        post { end(); if (::finder.isInitialized) finder.close() }
        loop.shutdown()
        loop.awaitTermination(3, TimeUnit.SECONDS)
        loop.shutdownNow()
        ssh.close()
        show.shutdown()
    }

    /** The permission is over: every connection ends. */
    private fun end() {
        if (ended) return
        ended = true
        show.end()
        views.toList().forEach(RemoteView::close)
        for (device in devices.values) {
            device.link?.close()
            device.retry?.cancel(false)
            device.data = device.data.copy(connection = Connection.UNREACHABLE, thumbnail = null)
        }
        publish()
    }

    /** The own screen has been off for long: every connection ends, and the pupils' screens are free of the own one. */
    @Volatile
    public var isResting: Boolean = false
        private set

    /**
     * What was switched on stays on the devices. Until [tryNow] nothing is looked for. Both take effect in the order in
     * which they are called; the result is there when it is done.
     */
    public fun rest(): Future<*> = try {
        loop.submit(::restNow)
    } catch (_: RejectedExecutionException) {
        CompletableFuture.completedFuture(null) // closed
    }

    private fun restNow() {
        if (isResting || ended) return
        isResting = true
        show.end()
        views.toList().forEach(RemoteView::close)
        finder.pause()
        for (device in devices.values) {
            device.retry?.cancel(false)
            val link = device.link ?: continue
            closed(device) // now, not when the connection notices: tryNow may follow at once
            link.close()
        }
    }

    /** Somebody looks at the page again: every device at once, instead of after the pause that has grown meanwhile. */
    public fun tryNow(): Unit = post {
        if (ended || !::finder.isInitialized) return@post
        if (isResting) {
            isResting = false
            finder.resume()
        }
        for (device in devices.values) {
            if (device.link != null) continue
            device.failures = 0
            finder.resolve(device.name)
            if (device.data.connection != Connection.ASLEEP && device.data.connection != Connection.GONE) connect(device)
        }
    }

    /** The tablet has another network or address. */
    public fun networkChanged(): Unit = post { if (::finder.isInitialized) finder.networkChanged() }

    // --- The thread

    internal fun post(block: () -> Unit) { after(0, block) }

    internal fun after(millis: Long, block: () -> Unit): ScheduledFuture<*>? = try {
        loop.schedule({ try { block() } catch (error: Throwable) { log.error("classroom", error) } }, millis, TimeUnit.MILLISECONDS)
    } catch (_: RejectedExecutionException) {
        null                                     // closed
    }

    private fun <T> ask(otherwise: T, block: () -> T): T = try {
        loop.submit<T> { block() }.get(5, TimeUnit.SECONDS)
    } catch (_: RejectedExecutionException) {
        otherwise
    }

    /** One device of the selected room. */
    internal inner class Device(var data: ClassroomDevice) {
        var address: InetAddress? = null
        var port = 0
        var boot = ""
        var link: Link? = null
        var retry: ScheduledFuture<*>? = null
        var failures = 0

        /** What this tablet wants of the device alone; without an entry the switch of the room counts. */
        val want = HashMap<RoomSwitch, Boolean>()

        /** Of these, what the device had before this tablet saw it: a colleague's, who may lift it again. */
        val adopted = HashSet<RoomSwitch>()

        /** The same for the restriction to apps. */
        var wantKiosk: KioskWish? = null

        /** No state has come since it connected. */
        var fresh = false
        var signAt = 0L
        var evaded = 0L
        var connectedAt = 0L

        val name: String get() = data.name
        val connected: Boolean get() = data.connection == Connection.CONNECTED

        fun has(switch: RoomSwitch): Boolean = data.has(switch)

        fun tell(vararg message: Pair<String, Any?>): Boolean {
            if (!connected) return false
            link?.send(Message(linkedMapOf(*message)))
            return true
        }
    }

    // --- Finding

    private fun found(device: Announced) {
        if (ended || device.name == settings.ownName) return
        seen[device.name] = device
        addRoom(device.room)
        if (device.room != room) {
            // It moved to another room.
            devices.remove(device.name)?.let(::drop)
            return publish()
        }
        place(device, isNew = settled)
    }

    private fun addRoom(name: String) {
        if (name !in rooms && rooms.size < MAX_ROOMS) rooms = rooms(rooms + name)
    }

    private fun place(found: Announced, isNew: Boolean) {
        var device = devices[found.name]
        if (device == null) {
            if (devices.size >= MAX_DEVICES) return
            device = Device(ClassroomDevice(found.name, found.room, found.seat))
            devices[found.name] = device
            if (isNew) {
                device.data = device.data.copy(mark = Mark.NEW)
                mutableEvents.tryEmit(ClassroomEvent.DeviceAdded(found.name))
            }
        } else if (device.boot.isNotEmpty() && found.boot.isNotEmpty() && device.boot != found.boot) {
            device.data = device.data.copy(mark = Mark.RESTARTED)
            mutableEvents.tryEmit(ClassroomEvent.DeviceRestarted(found.name))
            // The old connection belongs to the previous start.
            device.link?.close()
            device.link = null
            device.data = device.data.copy(connection = Connection.UNREACHABLE)
        }
        device.data = device.data.copy(seat = found.seat)
        if (found.boot.isNotEmpty()) device.boot = found.boot
        device.address = found.address
        device.port = found.port
        if (device.link == null) connect(device)
        publish()
    }

    private fun lost(name: String) {
        seen.remove(name)
        val device = devices[name] ?: return
        if (device.data.connection != Connection.ASLEEP) device.data = device.data.copy(connection = Connection.GONE)
        device.data = device.data.copy(thumbnail = null)
        publish()
    }

    private fun drop(device: Device) {
        device.retry?.cancel(false)
        device.link?.close()
        device.link = null
        show.removed(device)
    }

    public fun selectRoom(room: String): Unit = post {
        if (room == this.room || !SHORT_NAME.matches(room) || ended) return@post
        views.toList().forEach(RemoteView::close)
        show.end()
        devices.values.forEach(::drop)
        devices.clear()
        this.room = room
        addRoom(room)
        seen.values.filter { it.room == room }.forEach { place(it, isNew = false) }
        addAbsent()
        after(settleMillis) { adopt(room) }
        publish()
    }

    // --- Connections

    /** The control channel of a device: one thread reads, one writes what waits in [queue]. */
    internal inner class Link(private val device: Device) {
        private val queue = LinkedBlockingQueue<Message>(200)
        @Volatile private var connection: Outgoing? = null
        @Volatile private var closed = false
        private val name = device.name
        private val address = device.address!!
        private val port = device.port
        private val reader = Thread(::run, "classroom-$name").apply { isDaemon = true; start() }

        fun send(message: Message) { if (!queue.offer(message)) close() }

        fun close() {
            closed = true
            connection?.close()
            reader.interrupt()
        }

        private fun run() {
            var writer: Thread? = null
            try {
                connecting.acquire()
                val opened = try { ssh.connect(name, address, port, null) } finally { connecting.release() }
                connection = opened
                if (closed) return
                writer = Thread({ write(opened) }, "classroom-$name-out").apply { isDaemon = true; start() }
                val messages = MessageReader(opened.input, MAX_THUMBNAIL)
                var first = true
                while (true) {
                    val message = messages.next() ?: break
                    if (first) post { if (device.link === this) connected(device) }
                    first = false
                    // A device that sends faster than the room can follow waits.
                    while (loop.queue.size > 2000 && !closed) Thread.sleep(20)
                    post { if (device.link === this) received(device, message) }
                }
            } catch (error: IOException) {
                log.info("{}: {}", name, error.message ?: error.javaClass.simpleName)
            } catch (_: InterruptedException) {
            } finally {
                writer?.interrupt()
                connection?.close()
                post { if (device.link === this) closed(device) }
            }
        }

        private fun write(connection: Outgoing) {
            try {
                while (true) {
                    connection.output.write(queue.take().encode())
                    connection.output.flush()
                }
            } catch (_: IOException) {
                connection.close()
            } catch (_: InterruptedException) {
            }
        }
    }

    private fun connect(device: Device) {
        if (ended || isResting || device.address == null) return
        device.retry?.cancel(false)
        device.retry = null
        device.data = device.data.copy(connection = Connection.CONNECTING)
        // The first message: whether it should take pictures at all.
        device.link = Link(device).also { it.send(pictures()) }
    }

    private fun pictures() = Message(linkedMapOf("cmd" to "pictures", "on" to overview))

    private fun connected(device: Device) {
        device.failures = 0
        device.fresh = true
        device.connectedAt = now()
        device.data = device.data.copy(connection = Connection.CONNECTED)
        publish()
    }

    private fun closed(device: Device) {
        device.link = null
        val data = device.data
        val now = if (data.connection == Connection.GONE || data.connection == Connection.ASLEEP) data.connection else Connection.UNREACHABLE
        device.data = data.copy(connection = now, thumbnail = null, sign = null, shown = null)
        show.disconnected(device)
        if (now != Connection.GONE) retryLater(device)
        publish()
    }

    /**
     * Again and again: a device that lost its power says no goodbye, and mDNS reports nothing new when it comes
     * back, so only asking again finds it. One that sleeps is only asked for: an attempt to connect would wake it.
     */
    private fun retryLater(device: Device) {
        if (ended || isResting) return
        device.retry?.cancel(false)
        device.failures++
        device.retry = after(minOf(RETRY_MILLIS * device.failures, MAX_RETRY_MILLIS)) {
            if (devices[device.name] !== device || device.link != null || device.data.connection == Connection.GONE) return@after
            finder.resolve(device.name)
            // It takes no connection now, and announces itself when it wakes up.
            if (device.data.connection == Connection.ASLEEP) return@after retryLater(device)
            // Without an answer (Wi-Fi loses multicast) the last address.
            device.retry = after(ANSWER_MILLIS) {
                if (devices[device.name] === device && device.link == null && device.data.connection != Connection.GONE) connect(device)
            }
        }
    }

    /** Whether the tiles are on the screen; otherwise the devices take no pictures for them. */
    public fun setOverviewVisible(visible: Boolean): Unit = post {
        if (visible == overview) return@post
        overview = visible
        devices.values.forEach { it.link?.send(pictures()) }
    }

    // --- What the devices say

    private fun received(device: Device, message: Message) {
        val header = message.header
        when (header["type"]) {
            "state" -> state(device, header)
            "frame" -> message.payload?.let(Thumbnail::read)?.let { device.data = device.data.copy(thumbnail = it) }
            "icon" -> return icon(header, message.payload)
            "sleep" -> device.data = device.data.copy(connection = Connection.ASLEEP, thumbnail = null)
        }
        publish()
    }

    private fun icon(header: Map<String, Any?>, payload: ByteArray?) {
        val item = cleanPackages(listOf(header["package"])).firstOrNull() ?: cleanAddresses(listOf(header["address"])).firstOrNull() ?: return
        val pixels = iconPixels(payload) ?: return
        // Only what the devices offer, so that a device cannot fill the memory.
        if (mutableIcons.value.size >= MAX_ICONS || devices.values.none { it.data.offersItem(item) }) return
        mutableIcons.value += item to pixels
    }

    private fun ClassroomDevice.offersItem(item: String) = kioskApps.any { it.packageName == item } || kioskOffers.pages.any { it.address == item }

    /** Asks for the icons of what these devices can be restricted to, each at one device. They arrive in [kioskIcons]. */
    public fun askKioskIcons(names: Collection<String>? = null): Unit = post {
        val asked = HashSet(mutableIcons.value.keys)
        for (device in devices.values) {
            if (names != null && device.name !in names || Feature.KIOSK !in device.data.features || !device.data.kioskOffers.icons) continue
            val packages = device.data.kioskApps.map { it.packageName }.filter { it !in asked }
            val addresses = device.data.kioskOffers.pages.map { it.address }.filter { it !in asked }
            if ((packages + addresses).isNotEmpty() && device.tell("cmd" to "kiosk-icons", "packages" to packages, "addresses" to addresses)) {
                asked += packages + addresses
            }
        }
    }

    private fun state(device: Device, header: Map<String, Any?>) {
        val before = device.data
        val first = device.fresh
        val sign = Sign.of(header["sign"])
        if (sign != null && before.sign == null) {
            val age = (header["sign_age"] as? Number)?.toDouble()?.takeIf { it in 0.0..86_400.0 } ?: 0.0
            device.signAt = now() - (age * 1000).toLong()
        }
        device.data = before.copy(
            platform = if (header["platform"] == "android") "android" else "goldfish",
            features = Feature.read(header["features"]),
            locked = header["locked"] == true,
            blocks = Block.entries.filterTo(linkedSetOf()) { header[it.id] == true },
            kiosk = Restriction(cleanPackages(header["kiosk"]), cleanAddresses(header["kiosk_addresses"]), visibleName(header["kiosk_set"]), header["kiosk_home"] == true),
            kioskOffers = KioskOffers.read(header["kiosk_offers"]),
            gaps = Gap.read(header["incomplete"]),
            kioskApps = (header["kiosk_apps"] as? List<*>).orEmpty().take(MAX_KIOSK_APPS).mapNotNull { entry ->
                val app = entry as? Map<*, *>
                cleanPackages(listOf(app?.get("package"))).firstOrNull()?.let { KioskApp(it, cleanText(app?.get("name"), 40).ifEmpty { it }) }
            }.distinctBy { it.packageName },
            sign = sign,
            user = cleanText(header["user"], 64),
            versions = Versions.read(header["versions"]),
            picture = PictureState.of(header["picture"]) ?: PictureState.NONE,
            shown = ShowMode.of(header["shown"]),
        )
        noteKiosk(device, before.kiosk, first)
        if ((device.data.gaps - before.gaps).isNotEmpty()) mutableEvents.tryEmit(ClassroomEvent.Incomplete(device.name, device.data.gaps))
        if (!first) noteLifted(device, before)
        lifting[device.name]?.removeAll { !device.has(it) }
        if (device.data.kiosk.isEmpty) endingKiosk -= device.name
        remember(device, header["macs"])
        val evaded = header["webfilter_closed"] as? Long ?: 0
        if (evaded > device.evaded && !first) mutableEvents.tryEmit(ClassroomEvent.WebfilterEvaded(device.name))
        device.evaded = evaded
        if (sign != null && sign != before.sign && !first) mutableEvents.tryEmit(ClassroomEvent.SignRaised(device.name, device.data.seat, sign))
        if (first) {
            device.fresh = false
            restore(device)
            show.connected(device)
        }
        if (!first) insist(device)
        show.stateChanged(device, before.shown)
    }

    /**
     * Puts back what the device has not but should have: it was restarted, or joined the room. A restart must not
     * be a way out of the lock. And lifts what was switched off here while the device was away, but nothing else:
     * another teacher may have switched it on.
     */
    private fun restore(device: Device) {
        val again = ArrayList<RoomSwitch>()
        for (switch in RoomSwitch.ALL) {
            if (switch.feature !in device.data.features) continue
            val has = device.has(switch)
            if (!has && (device.want[switch] ?: roomFlags()[switch] ?: false)) {
                command(device, switch, true)
                again += switch
            } else if (has && lifting[device.name]?.contains(switch) == true) {
                command(device, switch, false)
            } else if (has && device.want[switch] == null && roomFlags()[switch] != true) {
                // Switched on before this tablet saw it: it stays so after a restart, too.
                device.want[switch] = true
                device.adopted += switch
            }
        }
        if (device.name in endingKiosk) tellKiosk(device, Restriction.NONE, KIOSK_MINUTES.first)
        val kiosk = restoreKiosk(device)
        if (again.isNotEmpty() || kiosk) mutableEvents.tryEmit(ClassroomEvent.Reapplied(device.name, again, kiosk))
    }

    /** Whoever connects first: what somebody has switched on wins over what somebody else has switched off, both while the device was away. */
    private fun insist(device: Device) {
        val wanted = insisting[device.name] ?: return
        if (now() - device.connectedAt > INSIST_MILLIS) {
            insisting -= device.name
            return
        }
        wanted.filterNot(device::has).forEach {
            wanted -= it
            command(device, it, true)
        }
    }

    /** What a colleague lifts must not come back after a restart only because this tablet had seen it. */
    private fun noteLifted(device: Device, before: ClassroomDevice) {
        for (switch in RoomSwitch.ALL) {
            if (device.has(switch) || !before.has(switch)) continue
            if (device.adopted.remove(switch)) device.want.remove(switch)
            if (device.want[switch] == null && adoptedFlags[room]?.remove(switch) == true) {
                roomFlags()[switch] = false
                devices.values.filter { it.has(switch) && it.want[switch] == null }.forEach {
                    it.want[switch] = true
                    it.adopted += switch
                }
            }
        }
    }

    /** A restriction this tablet has asked for; [until]: on the clock of [now]. */
    internal class KioskWish(val what: Restriction, val until: Long) {
        /** A device has said that it is in force. */
        var confirmed = false
    }

    /** Lifted on the device, or by a colleague: then nobody here may put it back. */
    private fun noteKiosk(device: Device, before: Restriction, first: Boolean) {
        val now = device.data.kiosk
        if (!now.isEmpty) {
            if (device.wantKiosk == null && roomKiosk[room] == null) {
                // From before this tablet saw it. How long it still lasts, the device does not say.
                val what = if (now.home || now.set.isNotEmpty()) Restriction(home = now.home, set = now.set) else now
                device.wantKiosk = KioskWish(what, now() + ADOPTED_MINUTES * 60_000L)
            } else if (device.wantKiosk == null) {
                device.wantKiosk = roomKiosk[room]?.let { KioskWish(it.what, it.until) }
            }
            device.wantKiosk?.confirmed = true
        } else if (!first && !before.isEmpty && device.wantKiosk?.confirmed == true) {
            device.wantKiosk = KioskWish(Restriction.NONE, Long.MAX_VALUE)
        }
    }

    private fun restoreKiosk(device: Device): Boolean {
        val wish = device.wantKiosk ?: roomKiosk[room] ?: return false
        val minutes = (wish.until - now()) / 60_000
        if (wish.what.isEmpty || minutes < 1 || !device.data.kiosk.isEmpty) return false
        return tellKiosk(device, wish.what, minutes.coerceAtMost(KIOSK_MINUTES.last.toLong()).toInt())
    }

    private fun tellKiosk(device: Device, wanted: Restriction, minutes: Int): Boolean {
        if (Feature.KIOSK !in device.data.features) return false
        val own = wanted.within(device.data.kioskApps, device.data.kioskOffers) ?: return false
        return device.tell("cmd" to "kiosk", *own.toWish().toTypedArray(), "minutes" to minutes)
    }

    /** After the start the switches show what the devices have, until one is used. */
    private fun adopt(room: String) {
        if (room != this.room || room in touched) return
        val connected = devices.values.filter { it.connected && !it.fresh }
        for (switch in RoomSwitch.ALL) {
            val able = connected.filter { switch.feature in it.data.features }
            val on = able.isNotEmpty() && able.all { it.has(switch) }
            roomFlags()[switch] = on
            adoptedFlags.getOrPut(room) { HashSet() }.run { if (on) add(switch) else remove(switch) }
        }
        publish()
    }

    private fun roomFlags() = flags.getOrPut(room) { HashMap() }

    // --- The switches

    /** The switch of the room: every device, also one that comes (back) later. */
    public fun setRoom(switch: RoomSwitch, on: Boolean): Unit = post {
        touched += room
        roomFlags()[switch] = on
        adoptedFlags[room]?.remove(switch)
        for (device in devices.values) {
            device.want.remove(switch)
            device.adopted -= switch
            command(device, switch, on)
        }
        publish()
    }

    /** One device; it keeps this after a restart. */
    public fun setDevice(name: String, switch: RoomSwitch, on: Boolean): Unit = post {
        val device = devices[name] ?: return@post
        device.want[switch] = on
        device.adopted -= switch
        command(device, switch, on)
    }

    private fun command(device: Device, switch: RoomSwitch, on: Boolean) {
        if (on) lifting[device.name]?.remove(switch) else lifting.getOrPut(device.name) { HashSet() } += switch
        if (on && !device.connected) insisting.getOrPut(device.name) { HashSet() } += switch else insisting[device.name]?.remove(switch)
        if (switch.feature !in device.data.features) return
        when (switch) {
            RoomSwitch.Lock -> device.tell("cmd" to if (on) "lock" else "unlock")
            is RoomSwitch.Blocked ->
                if (switch.block == Block.WEBFILTER && on) {
                    device.tell("cmd" to "webfilter", "on" to true, "settings" to webfilter.toMap())
                } else {
                    device.tell("cmd" to switch.block.id, "on" to on)
                }
        }
    }

    /** New settings, also for the devices where the filter is on. Keep them for the next start. */
    public fun setWebfilter(settings: WebfilterSettings): Unit = post {
        webfilter = settings
        devices.values.filter { Block.WEBFILTER in it.data.blocks }.forEach { command(it, RoomSwitch.Blocked(Block.WEBFILTER), true) }
        publish()
    }

    // --- Commands. names = null: every device of the room that offers it. They return whom they were sent to.

    private fun tell(names: Collection<String>?, feature: Feature, vararg message: Pair<String, Any?>): List<String> = ask(emptyList()) {
        devices.values.filter { (names == null || it.name in names) && it.connected && feature in it.data.features }
            .filter { it.tell(*message) }.map { it.name }
    }

    public fun reboot(names: Collection<String>? = null): List<String> = tell(names, Feature.REBOOT, "cmd" to "power", "action" to "reboot")

    /** Of Guppy and Android, only where something is waiting: Android restarts the tablet by itself afterwards. */
    public fun update(names: Collection<String>? = null): List<String> = ask(emptyList()) {
        devices.values.filter { (names == null || it.name in names) && it.connected && it.data.versions.isWaiting }
            .filter { it.tell("cmd" to "update") }.map { it.name }
    }

    /** Goldfish OS only. */
    public fun powerOff(names: Collection<String>? = null): List<String> = tell(names, Feature.POWEROFF, "cmd" to "power", "action" to "poweroff")

    /** Those of [names] (null: of the room) that sleep and would otherwise do what [feature] stands for: a command does not reach them. */
    public fun asleep(names: Collection<String>?, feature: Feature): List<String> = state.value.devices
        .filter { it.connection == Connection.ASLEEP && feature in it.features && (names == null || it.name in names) }.map { it.name }

    /** Android only: the same as at the start, without a restart. */
    public fun reset(names: Collection<String>? = null): List<String> = tell(names, Feature.RESET, "cmd" to "reset")

    /**
     * Android only: nothing but [wanted] for [minutes]; [Restriction.NONE] ends it. A tablet gets only what it offers, and
     * nothing if it offers none of it: one without [ClassroomDevice.kioskOffers] would take a set for the end. It may
     * still find nothing of a set installed, then [ClassroomDevice.kiosk] stays empty.
     *
     * As with the switches, a device that restarts, or comes later when [names] is null, gets it (again) for the time
     * that is left.
     */
    public fun kiosk(names: Collection<String>?, wanted: Restriction, minutes: Int): List<String> = ask(emptyList()) {
        val length = minutes.coerceIn(KIOSK_MINUTES)
        val until = if (wanted.isEmpty) Long.MAX_VALUE else now() + length * 60_000L
        if (names == null) roomKiosk[room] = KioskWish(wanted, until)
        devices.values.filter { names == null || it.name in names }.filter { device ->
            device.wantKiosk = KioskWish(wanted, until)
            if (wanted.isEmpty) endingKiosk += device.name else endingKiosk -= device.name
            device.connected && tellKiosk(device, wanted, length)
        }.map { it.name }
    }

    public fun clearSigns(names: Collection<String>? = null) {
        val raised = state.value.devices.filter { it.sign != null && (names == null || it.name in names) }.map { it.name }
        tell(raised, Feature.SIGN, "cmd" to "clear-sign")
    }

    /** Takes the mark "new" or "restarted" away. */
    public fun clearMark(name: String): Unit = post {
        devices[name]?.let { it.data = it.data.copy(mark = null) }
        publish()
    }

    /** Switches devices on that are off (Wake-on-LAN); Goldfish OS only. */
    public fun wake(names: Collection<String>? = null): List<String> {
        val (woken, macs) = ask(emptyList<String>() to emptyList<String>()) {
            val off = known.values.filter { it.room == room && (names == null || it.name in names) && devices[it.name]?.connected != true }
            off.map { it.name } to off.flatMap { it.macs }
        }
        if (macs.isNotEmpty()) Thread({ sendMagic(macs) }, "classroom-wake").apply { isDaemon = true; start() }
        return woken
    }

    private fun sendMagic(macs: List<String>) {
        val targets = try {
            NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback }
                .flatMap { it.interfaceAddresses }.mapNotNull { it.broadcast }.toList()
        } catch (_: IOException) {
            emptyList()
        } + InetAddress.getByAddress(ByteArray(4) { -1 })
        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                for (mac in macs) {
                    val packet = magicPacket(mac)
                    for (target in targets.distinct()) {
                        try { socket.send(DatagramPacket(packet, packet.size, target, 9)) } catch (_: IOException) { }
                    }
                }
            }
        } catch (error: IOException) {
            log.info("Wake-on-LAN: {}", error.message)
        }
    }

    private fun remember(device: Device, macs: Any?) {
        val valid = (macs as? List<*>).orEmpty().filterIsInstance<String>().filter(::validMac).distinct().take(4)
        if (valid.isEmpty() || known.size >= MAX_KNOWN && device.name !in known) return
        known[device.name] = KnownDevice(device.name, device.data.room, device.data.seat, valid)
    }

    private fun usable(device: KnownDevice) = DEVICE_NAME.matches(device.name) && SHORT_NAME.matches(device.room) &&
        SHORT_NAME.matches(device.seat) && device.macs.isNotEmpty() && device.macs.all(::validMac)

    /** Tiles for devices that are off but can be switched on. */
    private fun addAbsent() {
        for (device in known.values) {
            if (device.room != room || device.name in devices || device.name == settings.ownName) continue
            devices[device.name] = Device(ClassroomDevice(device.name, device.room, device.seat, Connection.GONE))
        }
        publish()
    }

    // --- The large view

    /** Opens the large view; [Classroom.setOverviewVisible] is the app's to call. */
    public fun openView(name: String, mode: ViewMode): RemoteView {
        clearMark(name)
        val view = RemoteView(name, mode, jpeg, { open(name, "view ${mode.id}") }) { closed -> post { views -= closed } }
        post { if (ended) view.close() else views += view }
        view.start()
        return view
    }

    /** One more connection to a device that is connected, or null. Not on the loop: it waits. */
    internal fun open(name: String, command: String): Outgoing? {
        val (address, port) = ask(null) {
            devices[name]?.takeIf { it.connected && !ended }?.let { it.address!! to it.port }
        } ?: return null
        return ssh.connect(name, address, port, command)
    }

    // --- The state

    internal fun publish() {
        if (publishDue) return
        publishDue = true
        after(PUBLISH_MILLIS) { publishDue = false; publishNow() }
        if (loop.isShutdown) publishNow()
    }

    private fun publishNow() {
        val raised = devices.values.filter { it.connected && it.data.sign != null }.sortedWith(compareBy({ it.signAt }, { it.name }))
        val connected = devices.values.filter { it.connected && !it.fresh }
        mutableState.value = ClassroomState(
            room, rooms,
            devices.values.map { device ->
                val order = raised.indexOf(device)
                device.data.copy(signOrder = if (order < 0) null else order + 1, canWake = !device.connected && device.name in known)
            }.sortedWith(SEAT_ORDER),
            RoomSwitch.ALL.associateWith { switch ->
                val on = roomFlags()[switch] ?: false
                val able = connected.filter { switch.feature in it.data.features }
                val have = able.count { it.has(switch) }
                SwitchState(on, if (able.isEmpty() || have == (if (on) able.size else 0)) null else SwitchState.Count(have, able.size))
            },
            webfilter, ended, known.values.toList(),
        )
    }

    private fun now() = System.nanoTime() / 1_000_000

    internal companion object {
        private const val MAX_ICONS = 500 // 16 KiB each
        const val ADOPTED_MINUTES = 60
        const val RETRY_MILLIS = 5000L

        /**
         * Every running app finds a device about a second after it wakes, and hardly anybody unlocks one by hand this
         * soon: later the last thing that reached the device counts.
         */
        const val INSIST_MILLIS = 5_000L
        const val MAX_RETRY_MILLIS = 30_000L
        const val ANSWER_MILLIS = 1500L
        const val PUBLISH_MILLIS = 30L
        const val MAX_DEVICES = 200
        const val MAX_ROOMS = 500
        const val MAX_KNOWN = 2000
        private val MAC = Regex("[0-9a-f]{2}(:[0-9a-f]{2}){5}")

        fun validMac(text: String) = MAC.matches(text) && text != "00:00:00:00:00:00" && text != "ff:ff:ff:ff:ff:ff"

        fun magicPacket(mac: String): ByteArray {
            val address = mac.split(":").map { it.toInt(16).toByte() }
            return ByteArray(6) { -1 } + ByteArray(16 * 6) { address[it % 6] }
        }

        private fun rooms(names: List<String>) = names.filter(SHORT_NAME::matches).distinct().sorted()
    }
}

private fun ClassroomDevice.has(switch: RoomSwitch): Boolean = when (switch) {
    RoomSwitch.Lock -> locked
    is RoomSwitch.Blocked -> switch.block in blocks
}
