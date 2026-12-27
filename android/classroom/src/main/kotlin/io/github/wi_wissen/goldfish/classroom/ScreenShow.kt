// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.util.concurrent.ScheduledFuture

/**
 * "Bildschirm zeigen": this tablet's screen on the devices. The app asks Android for the permission, takes the
 * tiles out of the picture, calls [start] and then offers frames while [State.active].
 */
public class ScreenShow internal constructor(
    private val classroom: Classroom, private val jpeg: JpegCodec, private val name: String,
) {
    /** [receivers]: how many devices get the picture now. */
    public data class State(val active: Boolean = false, val mode: ShowMode? = null, val receivers: Int = 0)

    private val mutableState = MutableStateFlow(State())
    public val state: StateFlow<State> = mutableState.asStateFlow()

    // Only on the classroom's loop.
    private var roomMode: ShowMode? = null
    private val wanted = LinkedHashMap<String, ShowMode>()
    private val carriers = HashMap<String, Carrier>()
    private var broadcast: Broadcast? = null
    private var pump: ScheduledFuture<*>? = null

    /** The connection that carries the picture to one device. */
    private inner class Carrier(val device: String, val to: Broadcast) {
        @Volatile var connection: Outgoing? = null
        @Volatile var receiver: Broadcast.Receiver? = null
        @Volatile var closed = false
        private var started = false

        fun start() {
            if (started) return
            started = true
            Thread(::run, "classroom-show-$device").apply { isDaemon = true; start() }
        }

        private fun run() {
            try {
                val opened = classroom.open(device, "view show")
                connection = opened
                if (opened != null && !closed) to.Receiver(opened.input, opened.output).also { receiver = it }.serve()
            } catch (_: IOException) {
                // The device is told again below.
            } finally {
                connection?.close()
                classroom.post { ended(this) }
            }
        }

        fun close() { closed = true; connection?.close() }
    }

    /** Shows the screen to [names], or to the room (null), then also to devices that come later. */
    public fun start(mode: ShowMode, names: Collection<String>? = null): Unit = classroom.post {
        if (names == null) roomMode = mode
        for (device in classroom.devices.values) {
            if (Feature.SHOW !in device.data.features || names != null && (device.name !in names || !device.connected)) continue
            carriers.remove(device.name)?.close()
            wanted[device.name] = mode
        }
        if (roomMode == null && wanted.isEmpty()) return@post
        if (broadcast == null) {
            broadcast = Broadcast(jpeg, name)
            tick()
        }
        apply()
        publish()
    }

    public fun stop(names: Collection<String>? = null): Unit = classroom.post { stopNow(names) }

    private fun stopNow(names: Collection<String>?) {
        if (names == null) roomMode = null
        for (device in wanted.keys.filter { names == null || it in names }) {
            wanted.remove(device)
            carriers.remove(device)?.close()
            classroom.devices[device]?.tell("cmd" to "show", "mode" to "off")
        }
        if (wanted.isEmpty() && (names == null || roomMode == null)) finish()
        publish()
    }

    private fun finish() {
        roomMode = null
        pump?.cancel(false)
        pump = null
        broadcast?.close()
        broadcast = null
    }

    /** A picture of this tablet's screen, about 5 a second. */
    public fun offerFrame(frame: Frame): Unit = classroom.post {
        // In order with start(): a still screen brings one picture only, it must not get lost.
        broadcast?.offer(frame)
    }

    private val encoder = java.util.concurrent.ScheduledThreadPoolExecutor(1) { Thread(it, "classroom-show").apply { isDaemon = true } }
        .apply { removeOnCancelPolicy = true }

    private fun tick() {
        val current = broadcast ?: return
        pump = try {
            encoder.scheduleWithFixedDelay({
                try {
                    val stalled = current.pump()
                    if (stalled.isNotEmpty()) classroom.post { carriers.values.filter { it.receiver in stalled }.forEach { it.connection?.close() } }
                    if (state.value.receivers != current.count) classroom.post(::publish)
                } catch (error: Throwable) { // the timer would swallow it, and the picture would stand still
                    org.slf4j.LoggerFactory.getLogger(ScreenShow::class.java).warn("show", error)
                }
            }, 0, PUMP_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            null
        }
    }

    // --- From the classroom, on its loop

    private fun apply() {
        val to = broadcast ?: return
        for ((name, mode) in wanted) {
            val device = classroom.devices[name] ?: continue
            if (!device.connected || name in carriers) continue
            // The picture follows when the device's state says that it takes it (stateChanged).
            device.tell("cmd" to "show", "mode" to mode.id)
            carriers[name] = Carrier(name, to)
        }
    }

    internal fun connected(device: Classroom.Device) {
        roomMode?.let { if (Feature.SHOW in device.data.features) wanted.putIfAbsent(device.name, it) }
        apply()
        publish()
    }

    internal fun disconnected(device: Classroom.Device) {
        carriers.remove(device.name)?.close()
    }

    internal fun removed(device: Classroom.Device) {
        disconnected(device)
        wanted.remove(device.name)
    }

    internal fun stateChanged(device: Classroom.Device, before: ShowMode?) {
        val shown = device.data.shown
        if (shown != null && shown == wanted[device.name]) carriers[device.name]?.start()
        // The pupil closed the window: the device says so.
        if (before == ShowMode.WINDOW && device.data.shown == null && wanted[device.name] == ShowMode.WINDOW) stopNow(listOf(device.name))
    }

    private fun ended(carrier: Carrier) {
        if (carriers[carrier.device] !== carrier) return
        carriers.remove(carrier.device)
        val device = classroom.devices[carrier.device]
        if (wanted[carrier.device] == ShowMode.WINDOW && device?.connected == true && carrier.receiver != null) {
            stopNow(listOf(carrier.device))
        } else {
            classroom.after(RETRY_MILLIS, ::apply)
        }
    }

    internal fun end() { if (broadcast != null) stopNow(null) }

    internal fun shutdown() { encoder.shutdownNow() }

    private fun publish() {
        val broadcast = broadcast
        mutableState.value = if (broadcast == null) State() else State(true, roomMode ?: wanted.values.firstOrNull(), broadcast.count)
    }

    private companion object {
        const val PUMP_MILLIS = 50L
        const val RETRY_MILLIS = 3000L
    }
}
