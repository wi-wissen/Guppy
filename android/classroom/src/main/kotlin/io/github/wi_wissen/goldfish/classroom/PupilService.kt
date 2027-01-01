// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.SchoolPublicKey
import io.github.wi_wissen.goldfish.config.Versions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.slf4j.LoggerFactory
import java.io.IOException
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

public class PupilConfig(
    /** DeviceConfig.name; the host certificate is for this name. */
    public val name: String,
    public val room: String,
    public val seat: String,
    internal val schoolKey: SchoolPublicKey,
    internal val hostKey: DeviceKey,
    /** For [hostKey] and [name], see [HostCertificate]. */
    internal val certificate: String,
    /** Changes with every start of the tablet, for example Settings.Global.BOOT_COUNT. */
    boot: String,
    public val features: Set<Feature> = Feature.ANDROID,
    kioskApps: List<KioskApp> = emptyList(),
    kioskOffers: KioskOffers = KioskOffers(),
    /** 0: a free one, for tests. */
    public val port: Int = ClassroomNetwork.PORT,
    /** Refuses connections from addresses that are not private. */
    public val lanOnly: Boolean = true,
) {
    internal val boot: String = boot.filter { it.isLetterOrDigit() }.take(12)

    /** What the teacher may choose for the kiosk. */
    public val kioskApps: List<KioskApp> = kioskApps
        .filter { it.packageName.length <= MAX_PACKAGE_NAME && PACKAGE_NAME.matches(it.packageName) }
        .distinctBy { it.packageName }.take(MAX_KIOSK_APPS)

    /** The start page, the lists of the school and the websites he or she may choose instead. */
    public val kioskOffers: KioskOffers = kioskOffers.clean().fitting(this.kioskApps)

    init {
        require(DEVICE_NAME.matches(name)) { "the device name must be room and number, as r204-07" }
        require(SHORT_NAME.matches(room) && SHORT_NAME.matches(seat)) { "room and number: a-z and 0-9" }
        require(HostCertificate.isValid(certificate, schoolKey, hostKey, name)) { "the certificate is not for this tablet" }
    }
}

public object ClassroomNetwork {
    public const val PORT: Int = 47100
    public const val SERVICE_TYPE: String = "_goldfish-classroom._tcp"
}

/** What the app does. Called one after the other on one background thread, so a call may take a moment. */
public interface PupilDevice {
    public fun setLocked(on: Boolean)

    /**
     * Returns whether the block is in force afterwards; only that is reported to the teacher. [settings]: only for
     * [Block.WEBFILTER]; called again with other settings while the filter is on.
     */
    public fun setBlock(block: Block, on: Boolean, settings: WebfilterSettings?): Boolean

    /** The goodbye has been sent. */
    public fun reboot()

    /** The same as "Zurücksetzen" on the start screen. */
    public fun reset()

    /**
     * [wanted]: only what [PupilConfig.kioskApps] and [PupilConfig.kioskOffers] have, names of sets as they stand there;
     * empty ends the kiosk. [minutes]: 1 to 480, the app ends the kiosk itself and says so with
     * [PupilService.kioskEnded]. Returns what is in force afterwards: nothing if none of it is on this tablet.
     */
    public fun setKiosk(wanted: Restriction, minutes: Int): Restriction

    /**
     * The icon of an app or a website of [PupilConfig.kioskApps] and [PupilConfig.kioskOffers], [item] being its package or
     * address: [KIOSK_ICON_SIZE] squared pixels (ARGB), or null if there is none. Called on a thread of its own, only with
     * [KioskOffers.icons].
     */
    public fun kioskIcon(item: String): IntArray? = null

    /** Show a notice "Neustart in 60 Sekunden" (command of the school server); [reboot] follows by itself. */
    public fun notifyReboot(seconds: Int)

    /** Of the app and of Android, which then restarts by itself. */
    public fun checkForUpdates()

    /** WebP of quality 60; the picture is already scaled. Called on a thread of its own. */
    public fun encodeThumbnail(thumbnail: Frame): ByteArray?

    /** Never while locked or in [ViewMode.WATCH]. */
    public fun input(event: RemoteInput)
}

/** What the capture has to deliver. */
public enum class CaptureDemand {
    /** Stop the capture. */
    NONE,

    /** At most one picture a second. */
    OVERVIEW,

    /** Up to five a second. */
    FULL,
}

public data class PupilState(
    /** A teacher is connected: signs are possible. */
    val connected: Boolean = false,
    /** "Fernansicht aktiv" */
    val viewed: Boolean = false,
    /** "Fernsteuerung aktiv" */
    val controlled: Boolean = false,
    val locked: Boolean = false,
    val blocks: Set<Block> = emptySet(),
    /** The kiosk a teacher has set. */
    val kiosk: Restriction = Restriction.NONE,
    /** The teacher shows the screen; [ShowMode.FULLSCREEN] covers everything, also the lock. */
    val showing: ShowMode? = null,
    val sign: Sign? = null,
    val capture: CaptureDemand = CaptureDemand.NONE,
)

/** The newest picture of the teacher's screen; [teacher]: the name of the device it comes from. */
public class ShownPicture(public val frame: Frame, public val mode: ShowMode, public val teacher: String)

/**
 * The pupil side: announces the tablet, lets teachers in and does what they ask through [PupilDevice]. The lock,
 * the blocks, the kiosk and the sign live here in memory; a new service starts without them.
 */
public class PupilService(
    private val config: PupilConfig,
    private val device: PupilDevice,
    private val jpeg: JpegCodec,
) : AutoCloseable {
    internal constructor(config: PupilConfig, device: PupilDevice, jpeg: JpegCodec, loopback: Boolean) : this(config, device, jpeg) {
        this.loopback = loopback
    }

    private val log = LoggerFactory.getLogger(PupilService::class.java)
    private var loopback = false
    private val worker = pool("classroom-device")
    private val timer = pool("classroom-timer")
    private val thumbs = pool("classroom-thumbnail")
    private val ssh = PupilSsh(config, Handler())
    private var announcer: Announcer? = null
    private val withheld = mutableSetOf<Feature>()
    private val gaps = linkedSetOf<Gap>()
    private var versions = Versions.NONE

    private val mutableState = MutableStateFlow(PupilState())
    private val mutableShown = MutableStateFlow<ShownPicture?>(null)

    public val state: StateFlow<PupilState> = mutableState.asStateFlow()

    /** The teacher's screen while pictures of it come, else null. */
    public val shown: StateFlow<ShownPicture?> = mutableShown.asStateFlow()

    // Everything below: guarded by lock.
    private val lock = Any()
    private var locked = false
    private val blocks = LinkedHashSet<Block>()
    private var kiosk = Restriction.NONE
    private var sign: Sign? = null
    private var signSince = 0L
    private var user = ""
    private var showing: ShowMode? = null
    private var showConnection: Incoming? = null
    private var picture = PictureState.NONE
    private var demand = CaptureDemand.NONE
    private val viewers = LinkedHashSet<Viewer>()
    private val views = LinkedHashSet<View>()
    private var newest: Frame? = null
    private var lastThumb: Frame? = null
    private var lastThumbData: ByteArray? = null
    private var lastThumbAt = 0L
    private var thumbDue: ScheduledFuture<*>? = null
    private var rebootDue = false

    /** A page is open that nobody may see or control from afar. */
    private var secluded = false

    /** Another account of the tablet is in front, which no teacher sees or controls. */
    private var absent = false

    /** The pictures of the time shortly after may still show that page; the newest of them counts at the end. */
    private var secludedEnd: ScheduledFuture<*>? = null
    private var held: Frame? = null

    /** The screen is off: there is no picture, whatever still arrives. */
    private var dark = false
    private var resting = false

    /** After waking, until a sign and the teacher's screen go because nobody has come back. */
    private var returning: ScheduledFuture<*>? = null

    /** The port in use. */
    public val port: Int get() = ssh.port

    /** Listens and announces the tablet. Throws IOException if the port is taken. */
    public fun start() {
        ssh.start()
        announcer = Announcer(config.name, config.room, config.seat, config.boot, ssh.port, loopback).also { it.start() }
        log.info("announced as {} on port {}", config.name, ssh.port)
    }

    /** Says goodbye and ends all connections. */
    override fun close() {
        announcer?.close()
        ssh.close()
        worker.shutdownNow()
        timer.shutdownNow()
        thumbs.shutdownNow()
    }

    /** The tablet has another network or address: announce it again. */
    public fun networkChanged() {
        announcer?.networkChanged()
    }

    /**
     * The tablet goes to sleep: teachers are told and see "asleep", and nobody can connect until [wake]. Returns when
     * the goodbye is out. Lock, blocks and restriction stay as they are, and so do a sign and a teacher's screen in
     * full: sleeping is no way out, and a question is not taken back by a dark screen.
     */
    public fun rest() {
        val told = synchronized(lock) {
            if (resting) return
            resting = true
            returning?.cancel(false)
            viewers.toList()
        }
        log.info("asleep")
        releaseKeys()
        told.forEach { it.tell(Message(mapOf("type" to "sleep"))) }
        announcer?.pause()
        Thread.sleep(if (told.isEmpty()) QUIET_MILLIS else GOODBYE_MILLIS)
        ssh.resting = true
    }

    /** Announces the tablet again at once. */
    public fun wake() {
        synchronized(lock) {
            if (!resting) return
            resting = false
            returning = timer.run(RETURN_MILLIS) {
                if (synchronized(lock) { viewers.isEmpty() && !resting }) forgetTeacher()
            }
        }
        log.info("awake")
        ssh.resting = false
        announcer?.resume()
    }

    /** What only the last teacher could see or end. */
    private fun forgetTeacher() {
        change { putSign(null); false }
        show(null)
    }

    // --- From the app

    /** Whether the screen is on. Without it teachers see that it is off, and no pictures are taken. */
    public fun setScreenOn(on: Boolean): Unit = change {
        if (dark == !on) return@change false
        dark = !on
        if (demand != CaptureDemand.NONE) picture = if (dark) PictureState.OFF else PictureState.STARTING
        false
    }

    /** Pictures of the screen, in any number while [PupilState.capture] asks for them; the module limits. */
    public fun offerFrame(frame: Frame) {
        val open = synchronized(lock) {
            if (demand == CaptureDemand.NONE || dark) return
            if (hidden()) {
                held = frame
                if (newest.let { it != null && it.width == frame.width && it.height == frame.height }) return
                null
            } else {
                newest = frame
                views.toList()
            }
        }
        setPicture(PictureState.OK)
        if (open == null) return offerNeutral(frame.width, frame.height)
        for (view in open) view.rfb.offer(frame)
        thumbLater()
    }

    /**
     * The device setup is open, or no longer: meanwhile teachers get a neutral picture instead of the screen,
     * their input is refused, and they are told why ([PictureState.PRIVATE]). Call it before the page shows
     * anything.
     */
    public fun setPrivate(on: Boolean) {
        val size = synchronized(lock) {
            if (secluded == on) return
            secluded = on
            secludedEnd?.cancel(false)
            secludedEnd = if (on) null else timer.run(SECLUDED_MILLIS, ::showAgain)
            newest?.takeIf { on }
        }
        if (on) releaseKeys()
        size?.let { offerNeutral(it.width, it.height) }
        change { true }
    }

    /**
     * Another account of the tablet is in front, or no longer: teachers get no picture and their input is refused, as at a
     * computer on which nobody uses the shared account ([PictureState.NONE]). Call it before that account comes.
     */
    public fun setAbsent(on: Boolean) {
        val size = synchronized(lock) {
            if (absent == on) return
            absent = on
            newest?.takeIf { on }
        }
        if (on) releaseKeys()
        size?.let { offerNeutral(it.width, it.height) }
        change { true }
        if (!on) showAgain()
    }

    private fun showAgain() {
        val frame = synchronized(lock) {
            if (secluded || absent) return
            secludedEnd = null
            held.also { held = null }
        }
        change { true }
        frame?.let(::offerFrame)
    }

    private fun offerNeutral(width: Int, height: Int) {
        val neutral = Frame(IntArray(width * height) { NEUTRAL }, width, height)
        val open = synchronized(lock) {
            if (demand == CaptureDemand.NONE) return
            newest = neutral
            views.toList()
        }
        for (view in open) view.rfb.offer(neutral)
        thumbLater()
    }

    /** [PictureState.NONE]: no capture is possible. */
    public fun setPicture(state: PictureState): Unit = change {
        if (picture != state && !dark && demand != CaptureDemand.NONE) { picture = state; true } else false
    }

    /** Raises a sign or takes it back; false if no teacher is connected. */
    public fun setSign(sign: Sign?): Boolean {
        var done = true
        change {
            if (sign != null && viewers.isEmpty()) { done = false; return@change false }
            putSign(sign)
        }
        return done
    }

    private fun putSign(new: Sign?): Boolean {
        if (new == sign) return false
        if (sign == null) signSince = now()      // a changed sign keeps its place
        sign = new
        return true
    }

    /**
     * Something of [PupilConfig.features] that the tablet cannot do at the moment, for example [Feature.CONTROL] while
     * its accessibility service is off. Teachers do not get it offered as long as that lasts.
     */
    public fun setAble(feature: Feature, able: Boolean): Unit = change { if (able) withheld.remove(feature) else withheld.add(feature) }

    /** A block does not hold completely: every teacher sees a warning. */
    public fun setGap(gap: Gap, there: Boolean): Unit = change { if (there) gaps.add(gap) else gaps.remove(gap) }

    /** Of this tablet, and what is waiting for it. */
    public fun setVersions(now: Versions): Unit = change { (now != versions).also { versions = now } }

    /** Who is signed in to "Meine Dateien"; "" for the guest. */
    public fun setUser(name: String): Unit = change {
        val clean = cleanText(name, 64)
        (clean != user).also { user = clean }
    }

    /** A block changed by something else than [PupilDevice.setBlock], or in force before [start]. */
    public fun blockChanged(block: Block, on: Boolean): Unit = change { if (on) blocks.add(block) else blocks.remove(block) }

    /**
     * The lock page came or went without [PupilDevice.setLocked], for example with a reset, or it was there before
     * [start]. Otherwise a teacher sees the wrong state and cannot lift the lock.
     */
    public fun lockChanged(on: Boolean) {
        lockTo(on)
    }

    /** The kiosk now in force, also one from before [start]; empty: none. */
    public fun kioskChanged(inForce: Restriction): Unit = change { (kiosk != inForce).also { kiosk = inForce } }

    /** The time of the kiosk is over. */
    public fun kioskEnded(): Unit = kioskChanged(Restriction.NONE)

    /** The pupil closed the window with the teacher's screen. */
    public fun closeShownWindow() {
        if (synchronized(lock) { showing == ShowMode.WINDOW }) show(null)
    }

    // --- State

    /** Runs [block] under the lock; if it returns true, everyone gets the new state. */
    private fun change(block: () -> Boolean) {
        val told = synchronized(lock) {
            val before = picture
            val changed = block()
            publish()
            if (changed || picture != before) viewers.toList() else emptyList()
        }
        told.forEach(Viewer::tellState)
    }

    /** Works out what the capture has to do and publishes the state. Under the lock. */
    private fun publish() {
        val wanted = when {
            views.isNotEmpty() -> CaptureDemand.FULL
            viewers.any { it.wantsPictures } -> CaptureDemand.OVERVIEW
            else -> CaptureDemand.NONE
        }
        if (wanted != demand) {
            if (demand == CaptureDemand.NONE) picture = if (dark) PictureState.OFF else PictureState.STARTING
            if (wanted == CaptureDemand.NONE) {
                // The teachers keep the last picture.
                picture = if (viewers.isEmpty()) PictureState.NONE else PictureState.PAUSED
                newest = null
                held = null
                lastThumb = null
                lastThumbData = null
            }
            demand = wanted
        }
        mutableState.value = PupilState(
            viewers.isNotEmpty(), demand != CaptureDemand.NONE, !closed() && views.any { it.mode == ViewMode.CONTROL }, locked,
            blocks.toSet(), kiosk, showing, sign, demand,
        )
    }

    private fun stateMessage(): Message = synchronized(lock) {
        val header = linkedMapOf<String, Any?>("type" to "state", "locked" to locked, "picture" to (if (absent) PictureState.NONE else if (hidden()) PictureState.PRIVATE else picture).id)
        for (block in Block.entries) header[block.id] = block in blocks
        header += listOf(
            "webfilter_closed" to 0, "sign" to (sign?.id ?: ""), "user" to user,
            "sign_age" to if (sign == null) 0 else (now() - signSince) / 1000, "room" to config.room, "seat" to config.seat,
            "macs" to emptyList<String>(), "shown" to (showing?.id ?: ""), "platform" to "android",
            "features" to (config.features - withheld).map { it.id }, "kiosk" to kiosk.packages.take(MAX_KIOSK_APPS), // a start page may have more
            "kiosk_apps" to config.kioskApps.map { linkedMapOf("package" to it.packageName, "name" to cleanText(it.label, 40)) },
            "kiosk_addresses" to cleanAddresses(kiosk.addresses), "kiosk_set" to kiosk.set, "kiosk_home" to kiosk.home, "kiosk_offers" to config.kioskOffers.toMap(),
            "incomplete" to gaps.map { it.id },
        )
        if (!versions.isEmpty) header["versions"] = versions.toMap()
        Message(header)
    }

    private fun now() = System.nanoTime() / 1_000_000

    /** No input reaches the tablet: locked, filled by the teacher's screen, or the device setup is open. Under the lock. */
    private fun closed() = locked || showing == ShowMode.FULLSCREEN || hidden()

    private fun hidden() = secluded || secludedEnd != null || absent

    /** Returns whether that is new. */
    private fun lockTo(on: Boolean): Boolean {
        val changed = synchronized(lock) { (on != locked).also { locked = on } }
        if (changed) {
            log.info(if (on) "locked" else "unlocked")
            if (on) releaseKeys()
        }
        change { changed }
        return changed
    }

    /** What a teacher holds down in a large view must not stay down behind the lock. */
    private fun releaseKeys() = synchronized(lock) { views.toList() }.forEach { it.release() }

    // --- Commands of a teacher

    private fun command(viewer: Viewer, header: Map<String, Any?>) {
        val on = header["on"] == true
        when (val name = header["cmd"]) {
            "pictures" -> viewer.pictures(on)
            "lock", "unlock" -> offered(Feature.LOCK) {
                val on = name == "lock"
                if (lockTo(on)) work { device.setLocked(on) }
                change { true }
            }
            "clear-sign" -> change { putSign(null); true }
            "power" -> if (header["action"] == "reboot") offered(Feature.REBOOT) { reboot(header["notice"] == true) }
            "update" -> work { device.checkForUpdates() }
            "reset" -> offered(Feature.RESET) {
                log.info("reset by a teacher")
                work { device.reset() }
                change { putSign(null); true }
            }
            "kiosk" -> offered(Feature.KIOSK) { kiosk(header) }
            "kiosk-icons" -> offered(Feature.KIOSK) { if (config.kioskOffers.icons) viewer.askIcons(header) }
            "show" -> offered(Feature.SHOW) { show(ShowMode.of(header["mode"])) }
            else -> Block.of(name)?.let { block -> offered(Feature.of(block)) { block(block, on, header["settings"]) } }
        }
    }

    private inline fun offered(feature: Feature, block: () -> Unit) {
        if (feature in config.features && synchronized(lock) { feature !in withheld }) block() else change { true }
    }

    private fun work(block: () -> Unit) {
        // Nobody can make the queue grow without end.
        if (worker.queue.size > MAX_WORK) return
        worker.run(block)
    }

    private fun block(block: Block, on: Boolean, settings: Any?) = work {
        val filter = if (block == Block.WEBFILTER && on) WebfilterSettings.read(settings) ?: WebfilterSettings.DEFAULT else null
        val inForce = device.setBlock(block, on, filter)
        log.info("{}: {}", block.id, if (inForce) "blocked" else "not blocked")
        change { if (inForce) blocks.add(block) else blocks.remove(block); true }
    }

    private fun kiosk(header: Map<String, Any?>) {
        // Nothing of what was asked for is offered here: that is not the end of the kiosk.
        val wanted = readWish(header)?.within(config.kioskApps, config.kioskOffers) ?: return change { true }
        val minutes = (header["minutes"] as? Long ?: 60).coerceIn(KIOSK_MINUTES.first.toLong(), KIOSK_MINUTES.last.toLong()).toInt()
        work {
            val inForce = device.setKiosk(wanted, minutes)
            log.info("kiosk: {}", inForce)
            change { kiosk = inForce; true }
        }
    }

    private fun reboot(notice: Boolean) {
        if (synchronized(lock) { rebootDue.also { rebootDue = true } }) return
        log.info("restart by a teacher")
        if (notice) work { device.notifyReboot(NOTICE_SECONDS) }
        timer.run(if (notice) NOTICE_SECONDS * 1000L else 0L) {
            synchronized(lock) { viewers.toList() }.forEach { it.tell(Message(mapOf("type" to "power", "action" to "reboot"))) }
            timer.run(GOODBYE_MILLIS) {
                synchronized(lock) { rebootDue = false }
                work { device.reboot() }
            }
        }
    }

    // --- The teacher's screen

    private fun show(mode: ShowMode?) {
        val old = synchronized(lock) {
            if (mode == showing) null else { showing = mode; showConnection.also { showConnection = null } }
        }
        old?.close()
        if (mode == ShowMode.FULLSCREEN) releaseKeys()
        if (old != null || mode == null) mutableShown.value = null
        change { true }
    }

    private fun receiveShow(connection: Incoming) {
        val (mode, old) = synchronized(lock) {
            val mode = showing
            if (mode == null) null to null else mode to showConnection.also { showConnection = connection }
        }
        if (mode == null) {
            log.info("show refused: no teacher shows the screen")
            return
        }
        old?.close()
        var client: RfbClient? = null
        client = RfbClient(connection.input, connection.output, jpeg) { frame ->
            if (synchronized(lock) { showConnection === connection }) {
                mutableShown.value = ShownPicture(frame, mode, client!!.name)
            }
        }
        try {
            client.run()
        } finally {
            val ended = synchronized(lock) {
                (showConnection === connection).also { if (it) showConnection = null }
            }
            // The window is over with its connection; in full screen the cover stays, the teacher connects again.
            if (ended && mode == ShowMode.WINDOW) show(null)
        }
    }

    // --- Connections

    private inner class Handler : PupilSshHandler {
        override fun control(connection: Incoming) = Viewer(connection).serve()
        override fun view(connection: Incoming, mode: ViewMode) {
            if (mode == ViewMode.CONTROL && (Feature.CONTROL !in config.features || synchronized(lock) { Feature.CONTROL in withheld })) return
            View(connection, mode).serve()
        }
        override fun show(connection: Incoming) = receiveShow(connection)
    }

    /** One teacher. What waits to be sent does not pile up: one state, one picture, a few messages. */
    private inner class Viewer(private val connection: Incoming) {
        private var pictures = true

        /** Not counted in the first moments: the first message says whether the teacher wants pictures. */
        private var settled = false
        val wantsPictures: Boolean get() = settled && pictures

        @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN") private val waiting = Object()
        private var state = true
        private var thumb: ByteArray? = null
        private val messages = ArrayDeque<Message>()

        /** Items whose icon the teacher has asked for: "package" or "address", and which. */
        private var icons = ArrayDeque<Pair<String, String>>()
        private var ended = false

        fun serve() {
            log.info("teacher connected")
            synchronized(lock) { viewers += this; publish() }
            val writer = Thread(::write, "classroom-tell").apply { isDaemon = true; start() }
            val settle = timer.run(PICTURES_GRACE_MILLIS) { if (!settled) pictures(true) }
            try {
                val reader = MessageReader(connection.input, keepPayload = 0)
                while (true) command(this, (reader.next() ?: break).header)
            } finally {
                settle?.cancel(false)
                synchronized(waiting) { ended = true; waiting.notifyAll() }
                writer.interrupt()
                var last = false
                change {
                    viewers -= this
                    last = viewers.isEmpty() && !resting
                    false
                }
                log.info("teacher disconnected")
                // Nobody sees the sign any more, and the pupil could not take it back.
                if (last) forgetTeacher()
            }
        }

        fun pictures(on: Boolean) {
            var last: ByteArray? = null
            change {
                pictures = on
                settled = true
                if (on) last = lastThumbData
                false
            }
            last?.let(::tellThumb)
        }

        /** A new question replaces the one before, so that they do not pile up. */
        fun askIcons(header: Map<String, Any?>) {
            val wanted = Restriction(cleanPackages(header["packages"]), cleanAddresses(header["addresses"])).within(config.kioskApps, config.kioskOffers) ?: return
            put { icons = ArrayDeque(wanted.packages.map { "package" to it } + wanted.addresses.map { "address" to it }) }
        }

        private fun icon(kind: String, item: String): Message? {
            val pixels = try {
                device.kioskIcon(item)
            } catch (error: RuntimeException) {
                log.warn("no icon: {}", error.javaClass.simpleName)
                null
            }
            return pixels?.let(::iconBytes)?.let { Message(mapOf("type" to "icon", kind to item), it) }
        }

        fun tellState() = put { state = true }
        fun tellThumb(data: ByteArray) = put { thumb = data }
        fun tell(message: Message) = put { if (messages.size < 16) messages += message }

        private inline fun put(block: () -> Unit) = synchronized(waiting) { block(); waiting.notifyAll() }

        private fun write() {
            try {
                while (true) {
                    var icon: Pair<String, String>? = null
                    val next = synchronized(waiting) {
                        while (!ended && !state && thumb == null && messages.isEmpty() && icons.isEmpty()) waiting.wait()
                        when {
                            ended -> return
                            state -> { state = false; null }
                            messages.isNotEmpty() -> messages.removeFirst()
                            thumb != null -> Message(mapOf("type" to "frame", "kind" to "thumb"), thumb).also { thumb = null }
                            else -> { icon = icons.removeFirst(); null }
                        }
                    }
                    val message = next ?: icon.let { if (it == null) stateMessage() else icon(it.first, it.second) } ?: continue
                    connection.output.write(message.encode())
                    connection.output.flush()
                }
            } catch (_: IOException) {
                connection.close()
            } catch (_: InterruptedException) {
            }
        }
    }

    /** One large view. */
    private inner class View(private val connection: Incoming, val mode: ViewMode) {
        private val translator = InputTranslator { event -> work { if (synchronized(lock) { !closed() }) device.input(event) } }
        val rfb = RfbView(connection.input, connection.output, config.name, jpeg, object : RfbInput {
            override fun key(down: Boolean, keysym: Int, xt: Int?) = input { translator.key(down, keysym, xt) }
            override fun pointer(mask: Int, x: Int, y: Int) = input { translator.pointer(mask, x, y) }
        })

        private fun input(block: () -> Unit) {
            if (mode == ViewMode.CONTROL && synchronized(lock) { !closed() }) synchronized(translator) { block() }
        }

        fun release() = synchronized(translator) { translator.reset() }

        fun serve() {
            log.info("large view opened ({})", mode.id)
            change { views += this; newest?.let(rfb::offer); false }
            val pump = Thread({
                try {
                    rfb.pump()
                } catch (error: Exception) {
                    log.info("large view: {}", error.message ?: error.javaClass.simpleName)
                } finally {
                    connection.close()
                }
            }, "classroom-view").apply { isDaemon = true; start() }
            try {
                rfb.run()
            } finally {
                rfb.end()
                pump.interrupt()
                change { views -= this; false }
                log.info("large view closed")
            }
        }
    }

    // --- The overview picture: 480 pixels, at most one a second, only when something changed

    private fun thumbLater() {
        synchronized(lock) {
            if (thumbDue != null || viewers.none { it.wantsPictures }) return
            thumbDue = thumbs.run(maxOf(0, lastThumbAt + THUMB_MILLIS - now()), ::thumb)
        }
    }

    private fun thumb() {
        val frame = synchronized(lock) { thumbDue = null; newest } ?: return
        val small = thumbnail(frame)
        val last = synchronized(lock) { lastThumb }
        if (last != null && last.width == small.width && last.height == small.height && last.pixels.contentEquals(small.pixels)) return
        val data = device.encodeThumbnail(small)?.takeIf { it.isNotEmpty() && it.size <= MAX_THUMBNAIL } ?: return
        val to = synchronized(lock) {
            if (demand == CaptureDemand.NONE) return
            lastThumb = small
            lastThumbData = data
            lastThumbAt = now()
            viewers.filter { it.wantsPictures }
        }
        to.forEach { it.tellThumb(data) }
    }

    private fun pool(name: String) = ScheduledThreadPoolExecutor(1) { Thread(it, name).apply { isDaemon = true } }
        .apply { removeOnCancelPolicy = true }

    private fun ScheduledThreadPoolExecutor.run(block: () -> Unit) { run(0, block) }

    private fun ScheduledThreadPoolExecutor.run(millis: Long, block: () -> Unit): ScheduledFuture<*>? = try {
        schedule({ try { block() } catch (error: Throwable) { log.error("classroom", error) } }, millis, TimeUnit.MILLISECONDS)
    } catch (_: RejectedExecutionException) {
        null                                     // closed meanwhile
    }

    internal companion object {
        const val PICTURES_GRACE_MILLIS = 700L
        const val GOODBYE_MILLIS = 700L

        /** For the goodbye over mDNS alone. */
        const val QUIET_MILLIS = 100L

        /** After waking: so long a teacher has time to come back before a sign and the teacher's screen are taken away. */
        const val RETURN_MILLIS = 15_000L
        const val NOTICE_SECONDS = 60
        const val THUMB_MILLIS = 1000L
        const val SECLUDED_MILLIS = 1000L
        const val NEUTRAL = 0xFF1B2B4B.toInt()
        const val THUMB_SIDE = 480
        const val MAX_WORK = 500

        /** [frame] with its longer side at most [THUMB_SIDE]: the mean of the pixels. */
        fun thumbnail(frame: Frame): Frame {
            val scale = minOf(1.0, THUMB_SIDE.toDouble() / maxOf(frame.width, frame.height))
            val width = (frame.width * scale).roundToInt().coerceAtLeast(1)
            val height = (frame.height * scale).roundToInt().coerceAtLeast(1)
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                val y0 = y * frame.height / height
                val y1 = maxOf(y0 + 1, (y + 1) * frame.height / height)
                for (x in 0 until width) {
                    val x0 = x * frame.width / width
                    val x1 = maxOf(x0 + 1, (x + 1) * frame.width / width)
                    var red = 0
                    var green = 0
                    var blue = 0
                    for (row in y0 until y1) for (at in row * frame.width + x0 until row * frame.width + x1) {
                        val pixel = frame.pixels[at]
                        red += pixel ushr 16 and 0xff
                        green += pixel ushr 8 and 0xff
                        blue += pixel and 0xff
                    }
                    val count = (y1 - y0) * (x1 - x0)
                    pixels[y * width + x] = OPAQUE or (red / count shl 16) or (green / count shl 8) or (blue / count)
                }
            }
            return Frame(pixels, width, height)
        }
    }
}

internal const val MAX_THUMBNAIL = 2 * 1024 * 1024
