package io.github.wi_wissen.goldfish.server

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.BuildConfig
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.DeviceKey
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.config.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** What "Geräte-Einrichtung" shows about the school server. */
data class ServerStatus(val name: String? = null, val address: String = "", val code: String = "", val problem: ServerProblem? = null)

/** The permission of a signed-in teacher: a key made for this session and its certificate until midnight. */
class TeacherPass(val key: DeviceKey, val certificate: TeacherCertificate)

/**
 * The optional school server. Without `server.json` and without a pairing by hand nothing here runs, and a server
 * that does not answer changes nothing.
 */
class ServerController(private val context: Context, private val graph: AppGraph) {
    private val mutex = Mutex()
    private val status = MutableStateFlow(ServerStatus())
    val state: StateFlow<ServerStatus> = status.asStateFlow()

    private val teacher = MutableStateFlow<TeacherPass?>(null)
    val teacherPass: StateFlow<TeacherPass?> = teacher.asStateFlow()
    private var session: SchoolSession? = null
    private var ending: Job? = null

    /** The update channel the server wants for this room. */
    @Volatile
    var channel: String? = null
        private set

    private var stored: ServerState = ServerState.EMPTY
        get() {
            if (field === ServerState.EMPTY) field = graph.config.secret(STATE)?.let(ServerState::parse) ?: ServerState.EMPTY
            return field
        }
        set(value) {
            field = value
            graph.config.putSecret(STATE, value.toBytes())
        }

    val pairing: Pairing? get() = stored.pairing

    private fun sync(): ServerSync {
        val name = checkNotNull(graph.config.settings()).device.name
        return ServerSync(DeviceIdentity(graph.state.deviceId, name), ::find)
    }

    private fun show(problem: ServerProblem? = null) {
        status.value = pairing?.let { ServerStatus(it.name, it.address, it.code, problem) } ?: ServerStatus(problem = problem)
    }

    /** Pairs if `server.json` says so, reports this tablet and takes changed settings over. */
    suspend fun run() = mutex.withLock {
        withContext(Dispatchers.IO) {
            val config = graph.config.model(ConfigFile.SERVER) as? ServerConfig
            if (config == null && pairing == null) return@withContext
            val result = try {
                sync().run(stored, config, inventory())
            } catch (e: ServerException) {
                show(e.problem)
                return@withContext
            }
            stored = result.state
            channel = result.updates
            result.settings?.let { update ->
                graph.config.take(update.files, update.wallpaper)
                graph.applySettings()
                stored = result.state.applied(update)
            }
            result.problem?.let { Log.w("Guppy", "school server: ${it.problem}") }
            show(result.problem?.problem)
        }
    }

    private fun inventory(): Inventory {
        val device = checkNotNull(graph.config.settings()).device
        return Inventory(
            room = device.room,
            number = device.number,
            teacher = device.role == DeviceRole.TEACHER,
            model = Build.MODEL,
            vendor = Build.MANUFACTURER,
            version = "Guppy ${BuildConfig.VERSION_NAME}",
            updates = channel ?: if (device.updates == "testing") "testing" else "stable",
        )
    }

    // --- Pairing by hand

    suspend fun inspect(address: String): Peer = withContext(Dispatchers.IO) { sync().inspect(address) }

    suspend fun pair(peer: Peer, adminPassword: CharArray) {
        mutex.withLock {
            withContext(Dispatchers.IO) { stored = sync().pair(stored, peer, adminPassword) }
            show()
        }
        run()
    }

    suspend fun unpair() = mutex.withLock {
        endSession()
        channel = null
        stored = ServerState.EMPTY
        show()
    }

    /** Before anybody asks: what is stored. */
    fun load() = show()

    // --- Persons

    /** A person has signed in. For teachers with a school key this opens the classroom until midnight. */
    fun begin(opened: SchoolSession) {
        endSession()
        session = opened
        if (opened.person.role != Role.TEACHER) return
        try {
            val key = DeviceKey.generate()
            val certificate = opened.teacherCertificate(key.publicKeyLine) ?: return
            teacher.value = TeacherPass(key, certificate)
            ending = graph.scope.launch {
                while (Instant.now() < certificate.validUntil) {
                    delay(Duration.between(Instant.now(), certificate.validUntil).toMillis().coerceIn(1, 60_000))
                }
                dropPass()
            }
        } catch (e: ServerException) {
            Log.w("Guppy", "no teacher permission: ${e.problem}")
        }
    }

    private fun dropPass() {
        if (teacher.value == null) return
        teacher.value = null
        graph.teacher.end()
    }

    fun endSession() {
        ending?.cancel()
        dropPass()
        val open = session ?: return
        session = null
        graph.scope.launch(Dispatchers.IO) { runCatching { open.signOut() } }
    }

    // --- Finding

    @Suppress("DEPRECATION") // the replacement of resolveService exists from Android 14 on
    private fun find(timeoutMillis: Long): List<FoundServer> {
        val manager = context.getSystemService(NsdManager::class.java)
        val found = CopyOnWriteArrayList<FoundServer>()
        val waiting = LinkedBlockingQueue<NsdServiceInfo>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(type: String, code: Int) = Unit
            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onServiceFound(service: NsdServiceInfo) {
                waiting += service
            }
            override fun onServiceLost(service: NsdServiceInfo) = Unit
        }
        manager.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, listener)
        try {
            val end = System.nanoTime() + timeoutMillis * 1_000_000
            // Older versions resolve only one service at a time.
            while (true) {
                val left = end - System.nanoTime()
                val service = (if (left <= 0) null else waiting.poll(left, TimeUnit.NANOSECONDS)) ?: break
                val done = CountDownLatch(1)
                manager.resolveService(
                    service,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, code: Int) = done.countDown()
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            found += info.server()
                            done.countDown()
                        }
                    },
                )
                done.await(RESOLVE_MS, TimeUnit.MILLISECONDS)
            }
        } finally {
            manager.stopServiceDiscovery(listener)
        }
        return found.toList()
    }

    @Suppress("DEPRECATION")
    private fun NsdServiceInfo.server(): FoundServer {
        fun text(key: String) = attributes[key]?.decodeToString()
        val addresses = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) hostAddresses else listOfNotNull(host)
        return FoundServer(
            text("name") ?: serviceName,
            addresses.mapNotNull { it.hostAddress }.sortedBy { ':' in it },
            text("roles").orEmpty().split(',').filter(String::isNotEmpty).toSet(),
        )
    }

    private companion object {
        const val STATE = "server-state"
        const val SERVICE = "_goldfish-server._tcp"
        const val RESOLVE_MS = 5_000L
    }
}

/** A sentence for "Geräte-Einrichtung" and the sign-in. */
fun ServerProblem.text(): Int = when (this) {
    ServerProblem.UNREACHABLE -> R.string.server_unreachable
    ServerProblem.NOT_FOUND -> R.string.server_not_found
    ServerProblem.WRONG_CERTIFICATE -> R.string.server_wrong_certificate
    ServerProblem.WRONG_KEY -> R.string.server_wrong_key
    ServerProblem.TWO_SERVERS -> R.string.server_two
    ServerProblem.WRONG_PASSWORD -> R.string.login_wrong
    ServerProblem.TOO_MANY_ATTEMPTS -> R.string.server_too_many
    ServerProblem.NOT_PAIRED -> R.string.server_not_paired
    ServerProblem.SIGNED_OUT -> R.string.drive_closed
    ServerProblem.DENIED, ServerProblem.BAD_ANSWER -> R.string.server_refused
    ServerProblem.NO_SERVER -> R.string.server_no_role
    ServerProblem.BAD_SETTINGS -> R.string.server_bad_settings
}
