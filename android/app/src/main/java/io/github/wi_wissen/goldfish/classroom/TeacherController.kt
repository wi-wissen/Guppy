package io.github.wi_wissen.goldfish.classroom

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import androidx.core.content.edit
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.config.ClassroomConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.DeviceRole
import kotlinx.coroutines.Job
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

    /** False without a school key, and on a pupil tablet unless a teacher is signed in. */
    val isAvailable: Boolean
        get() = permission() != null

    /**
     * A teacher could sign in here: there is a school key, and a school server that knows who is one. This only decides
     * whether the page offers it; what somebody may do is decided by [permission].
     */
    val canSignIn: Boolean
        get() = graph.config.settings()?.device?.role == DeviceRole.PUPIL && schoolKey() != null && graph.server.pairing != null

    /** Whether "Klassenraum" is offered on this device: somebody else than a teacher finds the way to the sign-in there. */
    val isOffered: Boolean
        get() = isAvailable || canSignIn

    private fun schoolKey() = (graph.config.model(ConfigFile.CLASSROOM) as? ClassroomConfig)?.schoolKey

    /** A fixed teacher tablet holds the school key. On others a teacher signs in at the school server. */
    private fun permission(): TeacherPermission? {
        val key = schoolKey() ?: return null
        if (graph.config.settings()?.device?.role == DeviceRole.TEACHER) {
            // Whoever finds a tablet without a screen lock would lead the room.
            return if (graph.control.isScreenLockSet) TeacherPermission.WithSchoolKey(key) else null
        }
        val pass = graph.server.teacherPass.value ?: return null
        return try {
            TeacherPermission.WithCertificate(pass.key, pass.certificate.text, key.publicKeyLine())
        } catch (_: IllegalArgumentException) {
            null // the server signs with another school key
        }
    }

    @Synchronized
    fun open(): Classroom? {
        if (!isAvailable) return null
        pageOpen = true
        current.value?.let { return it }
        val device = graph.config.settings()?.device ?: return null
        val permission = permission() ?: return null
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
        if (multicast.isHeld) multicast.release()
        graph.capture.release(classroom)
        Thread({ classroom.close() }, "classroom-close").start() // says goodbye over the network
    }

    /** "Bildschirm zeigen": starts the recording first, so that nobody sees a black screen when it fails. */
    suspend fun show(mode: ShowMode, names: Collection<String>?): Boolean {
        val classroom = current.value ?: return false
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
