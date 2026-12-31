package io.github.wi_wissen.goldfish.classroom

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.config.ClassroomConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.store.AdminAuth
import io.github.wi_wissen.goldfish.store.AdminRight
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The classroom on a teacher tablet: runs while the page is open, and as long as the own screen is shown. */
class TeacherController(private val context: Context, private val graph: AppGraph) {
    private val current = MutableStateFlow<Classroom?>(null)
    val classroom: StateFlow<Classroom?> = current.asStateFlow()

    private val prefs by lazy { context.getSharedPreferences("classroom", Context.MODE_PRIVATE) }
    private var jobs: Job? = null
    private var pageOpen = false
    private val multicast by lazy {
        context.applicationContext.getSystemService(WifiManager::class.java).createMulticastLock("guppy-teacher")
            .apply { setReferenceCounted(false) }
    }
    private val networks = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
            current.value?.networkChanged()
        }
    }

    private val alarms by lazy { context.getSystemService(AlarmManager::class.java) }
    private val restAlarm by lazy {
        PendingIntent.getBroadcast(context, 0, Intent(REST).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)
    }

    /**
     * Off the charger, a class does not stay open for long on a tablet that nobody looks at: it would go on all night,
     * and with it the own screen on those of the pupils. Android 11 ends the connections earlier, after some minutes
     * of rest.
     */
    private val use = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val classroom = current.value ?: return
            val now = Use.now(context, intent)
            if (now.screenOn) darkShow?.cancel() else if (intent.action == Intent.ACTION_SCREEN_OFF) endDarkShow(classroom)
            val awake = now.awake
            when {
                awake -> {
                    alarms.cancel(restAlarm)
                    multicast.acquire()
                    if (intent.action == Intent.ACTION_SCREEN_ON || intent.action == Intent.ACTION_POWER_CONNECTED) classroom.tryNow()
                }
                intent.action == REST -> {
                    val pending = goAsync() // Android keeps the tablet awake until then
                    val done = classroom.rest()
                    graph.scope.launch(Dispatchers.IO) {
                        try {
                            done.get(REST_WAIT_MS, TimeUnit.MILLISECONDS)
                        } catch (_: TimeoutException) {
                            Log.w("Guppy", "the class takes long to rest")
                        } finally {
                            // On the main thread, as everything else here: somebody may just have switched the screen on.
                            Handler(Looper.getMainLooper()).post {
                                if (classroom.isResting && !Use.now(context).awake) multicast.release()
                                pending.finish()
                            }
                        }
                    }
                }
                // Not to the second: that costs less.
                else -> alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + REST_MS, restAlarm)
            }
        }
    }

    /** The showing has ended because the screen was off. The page says so and sets it back. */
    val darkShowEnded = MutableStateFlow(false)
    private var darkShow: Job? = null

    /** Nobody shows a dark screen on purpose, and it covers those of the pupils: also on the charger. */
    private fun endDarkShow(classroom: Classroom) {
        if (!classroom.show.state.value.active) return
        darkShow?.cancel()
        // One minute only: an alarm could come much later.
        val awake = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "guppy:show")
        awake.acquire(DARK_MS + 10_000)
        darkShow = graph.scope.launch {
            try {
                delay(DARK_MS)
                if (!classroom.show.state.value.active) return@launch
                Log.i("Guppy", "the showing ends, the screen is off")
                darkShowEnded.value = true
                classroom.show.stop()
                delay(1_000) // until the pupils' tablets know it
            } finally {
                if (awake.isHeld) awake.release()
            }
        }
    }

    /** False without a school key, and on a pupil tablet unless a teacher is signed in. */
    val isAvailable: Boolean
        get() = graph.rights.permission() != null

    /**
     * A teacher could sign in here: there is a school key, and a school server that knows who is one. This only decides
     * whether the page offers it; what somebody may do is decided by [io.github.wi_wissen.goldfish.admin.Rights].
     */
    val canSignIn: Boolean
        get() = graph.state.finished && !graph.rights.isTeachersDevice && graph.config.model(ConfigFile.CLASSROOM) is ClassroomConfig && graph.server.pairing != null

    /** A fixed teacher tablet that has the school's key from the server only: it opens once, with the admin password. */
    val isLocked: Boolean
        get() = graph.state.finished && graph.control.isScreenLockSet && lockedKey() != null

    /** Only a teacher tablet may hold the usable key. */
    private fun lockedKey() = (graph.config.model(ConfigFile.CLASSROOM) as? ClassroomConfig)?.takeIf { graph.rights.isTeachersDevice && it.privateKey == null }?.lockedKey

    /** Slow on purpose, call it off the main thread. Wrong passwords count with those of the device setup. */
    fun unlock(password: String): AdminAuth.Result {
        val result = graph.auth.attempt {
            val held = graph.config.model(ConfigFile.CLASSROOM) as? ClassroomConfig
            // OpenSSH takes the bytes as they are, and a keyboard may send an umlaut in two parts.
            val key = lockedKey()?.let { lock -> setOf(password, Normalizer.normalize(password, Normalizer.Form.NFC)).firstNotNullOfOrNull(lock::open) }
            if (held == null || key == null) return@attempt null
            graph.config.put(ConfigFile.CLASSROOM, ClassroomConfig(held.publicKey, key, held.lockedKey).toBytes())
            AdminRight.ADMIN
        }
        if (result is AdminAuth.Result.Ok) graph.rights.refresh()
        return result
    }

    /** "Klassenraum" leads to a page that asks for something first. */
    val asksFirst: Boolean
        get() = canSignIn || isLocked

    /** Whether "Klassenraum" is offered on this device: somebody else than a teacher finds the way to the sign-in there. */
    val isOffered: Boolean
        get() = isAvailable || asksFirst

    @Synchronized
    fun open(): Classroom? {
        if (!isAvailable) return null
        pageOpen = true
        current.value?.let { return it }
        val device = graph.config.settings()?.device ?: return null
        val permission = graph.rights.permission() ?: return null
        val classroom = Classroom(
            ClassroomSettings(
                permission = permission,
                ownName = device.name,
                room = prefs.getString("room", null) ?: device.room,
                webfilter = prefs.getString("webfilter", null)?.let(WebfilterSettings::parse) ?: WebfilterSettings.DEFAULT,
                known = known(prefs.getString("known", null)),
            ),
            AndroidJpeg,
            graph.schoolSockets,
        )
        multicast.acquire()
        classroom.start()
        ContextCompat.registerReceiver(context, use, Use.changes().apply { addAction(REST) }, ContextCompat.RECEIVER_NOT_EXPORTED)
        context.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
            NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(),
            networks,
        )
        jobs = graph.scope.launch {
            launch {
                classroom.state.map { Triple(it.room, it.webfilter, it.known) }.distinctUntilChanged().collect { (room, webfilter, known) ->
                    prefs.edit {
                        putString("room", room)
                        putString("webfilter", webfilter.toJson())
                        putString("known", text(known))
                    }
                }
            }
            launch {
                classroom.show.state.map { it.active }.distinctUntilChanged().collectLatest { active ->
                    if (active) feed(classroom) else if (current.value === classroom) shownEnded()
                }
            }
        }
        current.value = classroom
        return classroom
    }

    /** The page of [classroom] is gone. While the own screen is shown, the connections stay. */
    @Synchronized
    fun close(classroom: Classroom) {
        if (current.value !== classroom) return // the page of the next teacher may be open already
        pageOpen = false
        if (current.value?.show?.state?.value?.active != true) end()
    }

    @Synchronized
    private fun shownEnded() {
        if (!pageOpen) end()
    }

    @Synchronized
    fun end() {
        val classroom = current.value ?: return
        current.value = null
        jobs?.cancel()
        jobs = null
        runCatching { context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networks) }
        runCatching { context.unregisterReceiver(use) }
        alarms.cancel(restAlarm)
        darkShow?.cancel()
        darkShowEnded.value = false
        if (multicast.isHeld) multicast.release()
        graph.capture.release(classroom)
        Thread({ classroom.close() }, "classroom-close").start() // says goodbye over the network
    }

    /** "Bildschirm zeigen": starts the recording first, so that nobody sees a black screen when it fails. */
    suspend fun show(mode: ShowMode, names: Collection<String>?): Boolean {
        val classroom = current.value ?: return false
        darkShowEnded.value = false
        if (!classroom.show.state.value.active) graph.capture.use(classroom, SHOW_MS, null)
        if (!graph.capture.start(mayAsk = true) || current.value !== classroom) {
            graph.capture.release(classroom)
            return false
        }
        classroom.show.start(mode, names)
        return true
    }

    private suspend fun feed(classroom: Classroom) {
        graph.capture.use(classroom, SHOW_MS, classroom.show::offerFrame)
        try {
            if (graph.capture.start()) {
                graph.capture.repeat(classroom)
                graph.capture.awaitStop()
            }
            classroom.show.stop() // Android or the teacher ended the recording
        } finally {
            graph.capture.release(classroom)
        }
    }

    companion object {
        private const val SHOW_MS = 200L
        internal const val REST = "io.github.wi_wissen.goldfish.CLASS_RESTS"
        private const val REST_WAIT_MS = 5_000L
        internal const val DARK_MS = 60_000L
        internal const val REST_MS = 10 * 60_000L

        fun text(known: List<KnownDevice>): String = JSONArray(
            known.map {
                JSONObject().put("name", it.name).put("room", it.room).put("seat", it.seat).put("macs", JSONArray(it.macs))
            },
        ).toString()

        fun known(text: String?): List<KnownDevice> = try {
            val list = JSONArray(text ?: "[]")
            (0 until list.length()).map(list::getJSONObject).map { device ->
                val macs = device.getJSONArray("macs")
                KnownDevice(
                    device.getString("name"),
                    device.getString("room"),
                    device.getString("seat"),
                    (0 until macs.length()).map(macs::getString),
                )
            }
        } catch (_: JSONException) {
            emptyList()
        }
    }
}
