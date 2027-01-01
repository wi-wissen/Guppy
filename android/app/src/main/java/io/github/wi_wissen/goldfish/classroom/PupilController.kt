package io.github.wi_wissen.goldfish.classroom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.util.Log
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.kiosk.ScreenRule
import io.github.wi_wissen.goldfish.look.AppIcons
import io.github.wi_wissen.goldfish.webapp.StartPages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** Runs the pupil side of the classroom on this tablet and connects it with the screen, the input and the switches. */
class PupilController(private val context: Context, private val graph: AppGraph) {
    private val current = MutableStateFlow<PupilService?>(null)

    /** Null on a teacher tablet, without a certificate of the school and before the setup. */
    val service: StateFlow<PupilService?> = current.asStateFlow()

    /** Seconds until an announced restart, for the notice on the screen. */
    val rebootNotice = MutableStateFlow<Int?>(null)

    private var job: Job? = null
    private var running: Any? = null
    private val multicast by lazy {
        context.applicationContext.getSystemService(WifiManager::class.java).createMulticastLock("guppy-classroom")
            .apply { setReferenceCounted(false) }
    }

    private val goodbye by lazy {
        context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "guppy:goodbye").apply { setReferenceCounted(false) }
    }

    /** Starts, stops or restarts the service so that it fits the configuration. */
    @Synchronized
    fun refresh() {
        val settings = graph.config.settings()
        if (graph.state.finished) graph.certificate.settle()
        val proof = graph.certificate.current()
        val wanted = settings?.takeIf { graph.state.finished && it.device.role == DeviceRole.PUPIL && proof != null }
        val identity = wanted?.let { listOf(it.device, proof!!.school, proof.certificate, it.android, it.netdrives != null) }
        if (identity == running && (identity == null || job?.isActive == true)) return
        val led = running != null
        stop()
        running = identity
        if (wanted == null || proof == null) {
            if (led) letGo()
            return
        }
        val config = PupilConfig(
            name = wanted.device.name,
            room = wanted.device.room,
            seat = wanted.device.number,
            schoolKey = proof.school,
            hostKey = graph.config.deviceKey(),
            certificate = proof.certificate,
            boot = graph.bootCount().toString(),
            features = if (wanted.netdrives == null) Feature.ANDROID - Feature.DRIVES else Feature.ANDROID,
            kioskApps = graph.catalog.kioskApps(TeacherKiosk.packages(wanted), graph.files.services.isNotEmpty()).map { KioskApp(it.packageName, it.label) },
            kioskOffers = TeacherKiosk.offers(wanted),
            port = graph.classroomPort,
        )
        val before = ending
        job = graph.scope.launch {
            before?.join() // there is only one port
            while (true) {
                try {
                    run(config)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("Guppy", "classroom ended: ${e.where()}")
                }
                delay(RETRY_MS)
            }
        }
    }

    /** The device setup is in front: no teacher sees or controls it. */
    fun setPrivate(on: Boolean) {
        // A second page may open before the first one is gone.
        val private = privatePages.addAndGet(if (on) 1 else -1) > 0
        current.value?.setPrivate(private)
    }

    private val privatePages = AtomicInteger()

    /** Before a further account comes to the front: nothing of it may be seen for a moment. */
    fun setAbsent(on: Boolean) {
        current.value?.setAbsent(on)
    }

    /** The service before this one, which may still be closing. */
    @Volatile
    internal var ending: Job? = null
        private set
    private val secluded get() = privatePages.get() > 0

    @Synchronized
    fun stop() {
        job?.let {
            it.cancel()
            ending = it
        }
        job = null
        running = null
    }

    /** No teacher reaches this tablet any more, so nobody could lift what the last one has set. */
    private fun letGo() {
        val before = ending
        ending = graph.scope.launch {
            before?.join()
            graph.setScreenLocked(false)
            graph.kiosk.endTemporary()
            graph.blocks.liftAll()
        }
    }

    private suspend fun run(config: PupilConfig) {
        val pupil = PupilService(config, Device(), AndroidJpeg)
        graph.files.session.value?.let { pupil.setUser(it.user) }
        var blocks = graph.blocks.active.value
        blocks.forEach { pupil.blockChanged(it, true) }
        pupil.follow(graph.kiosk.screen.value)
        pupil.setPrivate(secluded)
        pupil.setAbsent(graph.accounts.away.value)
        pupil.setAble(Feature.CONTROL, GuppyAccessibilityService.instance.value != null)
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val networks = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) = pupil.networkChanged()
            override fun onLost(network: Network) = pupil.networkChanged()
        }
        val use = MutableStateFlow(Use.now(context))
        val screen = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val now = Use.now(context, intent)
                // Android may stop everything as soon as the screen is off; the goodbye needs a moment.
                if (use.value.awake && !now.awake) goodbye.acquire(GOODBYE_MS)
                use.value = now
            }
        }
        pupil.setScreenOn(use.value.screenOn)
        try {
            start(pupil)
            connectivity.registerNetworkCallback(
                NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(),
                networks,
            )
            context.registerReceiver(screen, Use.changes())
            use.value = Use.now(context) // it may have changed in between
            current.value = pupil
            pupil.setPrivate(secluded) // it may have changed in between
            coroutineScope {
                launch {
                    graph.accounts.away.collect(pupil::setAbsent)
                }
                launch {
                    use.map { it.screenOn }.distinctUntilChanged().collect(pupil::setScreenOn)
                }
                launch(Dispatchers.IO) {
                    // Off the charger, a tablet with a dark screen lets go of the classroom: teachers see that it
                    // sleeps, and nothing wakes it.
                    use.map { it.awake }.distinctUntilChanged().collect { awake ->
                        if (awake) {
                            multicast.acquire()
                            pupil.wake()
                        } else {
                            pupil.rest()
                            multicast.release()
                            if (goodbye.isHeld) goodbye.release()
                        }
                    }
                }
                launch {
                    combine(pupil.state.map { it.capture }, use.map { it.screenOn }, graph.accounts.away) { demand, on, away -> demand to (on && !away) }.distinctUntilChanged().collectLatest { (demand, screenOn) ->
                        if (!screenOn) return@collectLatest graph.capture.release(pupil)
                        // Trouble with a picture must not end the connection, and with it the lock and the blocks.
                        while (true) {
                            try {
                                ScreenFeed(context, graph.capture, pupil, graph.overlays.overlay).run(demand)
                                break
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: RuntimeException) {
                                Log.e("Guppy", "pictures ended: ${e.where()}")
                                delay(RETRY_MS)
                            }
                        }
                    }
                }
                launch {
                    // The service of the shared account rests while another one is in front.
                    combine(GuppyAccessibilityService.instance, graph.accounts.away) { service, away -> service != null || away }.collect { pupil.setAble(Feature.CONTROL, it) }
                }
                launch {
                    graph.versions.collect(pupil::setVersions)
                }
                launch {
                    // An exam without files that Android does not keep closed: the teacher has to know.
                    graph.fileGuard.gap.collect { pupil.setGap(Gap.FILES, it) }
                }
                launch {
                    // A block can fall away and come back without the teacher.
                    graph.blocks.active.collect { now ->
                        (now - blocks).forEach { pupil.blockChanged(it, true) }
                        (blocks - now).forEach { pupil.blockChanged(it, false) }
                        blocks = now
                    }
                }
                launch {
                    // Also what was changed on the tablet itself, and a kiosk that ran out.
                    graph.kiosk.screen.collect { pupil.follow(it) }
                }
                launch {
                    pupil.state.map { it.controlled }.distinctUntilChanged().collect { controlled ->
                        if (!controlled) GuppyAccessibilityService.instance.value?.injector?.forget()
                    }
                }
                launch {
                    pupil.state.map { it.showing == ShowMode.FULLSCREEN }.distinctUntilChanged().collect(graph::setShowing)
                }
            }
        } finally {
            current.value = null
            runCatching { connectivity.unregisterNetworkCallback(networks) }
            runCatching { context.unregisterReceiver(screen) }
            if (multicast.isHeld) multicast.release()
            if (goodbye.isHeld) goodbye.release()
            graph.capture.release(pupil)
            graph.setShowing(false) // the picture of the teacher ends with the connection
            pupil.close()
        }
    }

    /** The kind and the place. The text of an exception may hold names of persons or files. */
    private fun Exception.where() = "${javaClass.simpleName}, ${stackTrace.firstOrNull()}"

    private fun PupilService.follow(rule: ScreenRule) {
        lockChanged(rule.screenLocked)
        kioskChanged(graph.config.settings()?.let { TeacherKiosk.inForce(it, rule, graph.catalog::isInstalled) } ?: Restriction.NONE)
    }

    private suspend fun start(pupil: PupilService) {
        while (true) {
            try {
                pupil.start()
                return
            } catch (e: IOException) {
                // The port is still held by the service before this one.
                Log.w("Guppy", "classroom not started: ${e.javaClass.simpleName}")
                delay(RETRY_MS)
            }
        }
    }

    private companion object {
        const val RETRY_MS = 3_000L
        const val GOODBYE_MS = 3_000L
    }

    private inner class Device : PupilDevice {
        override fun setLocked(on: Boolean) = graph.setScreenLocked(on)

        override fun setBlock(block: Block, on: Boolean, settings: WebfilterSettings?) = graph.blocks.set(block, on, settings)

        override fun reboot() {
            rebootNotice.value = null
            graph.control.reboot()
        }

        override fun reset() {
            graph.reset.start()
        }

        override fun setKiosk(wanted: Restriction, minutes: Int): Restriction {
            val settings = graph.config.settings() ?: return Restriction.NONE
            if (wanted.isEmpty) {
                graph.kiosk.endTemporary()
                graph.showHome()
            } else {
                try {
                    graph.startKiosk(TeacherKiosk.entries(settings, wanted), minutes, wanted.set, wanted.home)
                } catch (_: IllegalArgumentException) {
                    // Nothing of it is here (any more). What was in force before stays.
                    return TeacherKiosk.inForce(settings, graph.kiosk.screen.value, graph.catalog::isInstalled)
                }
            }
            return TeacherKiosk.inForce(settings, graph.kiosk.screen.value, graph.catalog::isInstalled)
        }

        override fun kioskIcon(item: String): IntArray? =
            if (StartPages.isAddress(item)) graph.icons.pixels(item, KIOSK_ICON_SIZE) else graph.catalog.icon(item)?.let(appIcons::pixels)

        private val appIcons by lazy { AppIcons(context, KIOSK_ICON_SIZE) }

        override fun notifyReboot(seconds: Int) {
            graph.scope.launch {
                for (left in seconds downTo 1) {
                    rebootNotice.value = left
                    delay(1_000)
                }
                rebootNotice.value = null
            }
        }

        override fun checkForUpdates() {
            graph.updateNow()
        }

        override fun encodeThumbnail(thumbnail: Frame): ByteArray? {
            val bitmap = thumbnail.toBitmap()
            val out = ByteArrayOutputStream(32 * 1024)
            val done = bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 60, out)
            bitmap.recycle()
            return if (done) out.toByteArray() else null
        }

        override fun input(event: RemoteInput) {
            GuppyAccessibilityService.instance.value?.injector?.input(event)
        }
    }
}

fun Frame.toBitmap(): Bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)

object AndroidJpeg : JpegCodec {
    override fun encode(pixels: IntArray, width: Int, height: Int, quality: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream(64 * 1024)
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) { "no JPEG" }
        bitmap.recycle()
        return out.toByteArray()
    }

    override fun decode(jpeg: ByteArray, width: Int, height: Int): IntArray? {
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options) ?: return null
        if (bitmap.width != width || bitmap.height != height) return null
        return IntArray(width * height).also {
            bitmap.getPixels(it, 0, width, 0, 0, width, height)
            bitmap.recycle()
        }
    }
}
