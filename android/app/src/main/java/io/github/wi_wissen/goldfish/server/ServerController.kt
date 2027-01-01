package io.github.wi_wissen.goldfish.server

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.BuildConfig
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.apps.SchoolNetwork
import io.github.wi_wissen.goldfish.classroom.DeviceKey
import io.github.wi_wissen.goldfish.classroom.SchoolServerFinder
import io.github.wi_wissen.goldfish.classroom.TeacherPermission
import io.github.wi_wissen.goldfish.config.ClassroomConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.config.SchoolPublicKey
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant

/** What "Geräte-Einrichtung" shows about the school server. */
data class ServerStatus(
    val name: String? = null,
    val address: String = "",
    val code: String = "",
    val problem: ServerProblem? = null,
    /** One of the server's two passwords has a form this tablet cannot check. */
    val keepsOldPassword: Boolean = false,
    /** Why this tablet has no certificate for the classroom yet. */
    val certificate: ServerProblem? = null,
)

/** The permission of a signed-in teacher: a key made for this session and its certificate until midnight. */
class TeacherPass(val user: String, val key: DeviceKey, val certificate: TeacherCertificate) {
    /** Null if it has ended, or if the server signs with another key than the one of the school. */
    fun permission(school: SchoolPublicKey): TeacherPermission? = try {
        TeacherPermission.WithCertificate(key, certificate.text, school.line)
    } catch (_: IllegalArgumentException) {
        null
    }
}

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

    @Volatile
    private var known: ServerState? = null
    private var stored: ServerState
        get() = known ?: (graph.config.secret(STATE)?.let(ServerState::parse) ?: ServerState.EMPTY).also { known = it }
        set(value) {
            if (!graph.state.finished) return // given back while the server was answering
            known = value
            graph.config.putSecret(STATE, value.toBytes())
        }

    val pairing: Pairing? get() = stored.pairing
    val isUsed: Boolean get() = pairing != null || graph.config.model(ConfigFile.SERVER) != null

    private fun sync(): ServerSync {
        val name = checkNotNull(graph.config.settings()).device.name
        return ServerSync(DeviceIdentity(graph.state.deviceId, name), graph.schoolConnections, ::find)
    }

    /** Why the server signs nothing for this tablet. */
    @Volatile
    private var refused: ServerProblem? = null

    private fun show(problem: ServerProblem? = null) {
        status.value = pairing?.let { ServerStatus(it.name, it.address, it.code, problem, stored.keepsOldPassword, refused) } ?: ServerStatus(problem = problem)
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
            if (!graph.state.finished) return@withContext
            try {
                stored = result.state
                channel = result.updates
                result.settings?.let { update ->
                    graph.config.take(withOwnKey(withOwnRules(update.files)), update.wallpaper, update.adminPasswordHash, update.mainPasswordHash)
                    stored = result.state.applied(update)
                    graph.applySettings()
                }
            } catch (e: IOException) {
                Log.w("Guppy", "settings of the school server not stored: ${e.javaClass.simpleName}")
                show(ServerProblem.BAD_SETTINGS)
                return@withContext
            }
            // Not without the report: the certificate is for the name in it.
            if (result.reported) certify()
            result.problem?.let { Log.w("Guppy", "school server: ${it.problem}") }
            show(result.problem?.problem)
        }
    }

    /** A pupil tablet that has a school but no certificate for its name lets the server sign one. */
    private fun certify() {
        refused = null
        val isPupil = graph.config.settings()?.device?.role == DeviceRole.PUPIL
        if (!isPupil || graph.config.model(ConfigFile.CLASSROOM) == null || graph.certificate.current() != null) return
        try {
            val certificate = sync().hostCertificate(stored, graph.config.deviceKey().publicKeyLine, inventory())
            if (graph.certificate.keep(certificate)) graph.pupil.refresh() else refused = ServerProblem.BAD_ANSWER
        } catch (e: ServerException) {
            refused = e.problem
        }
        refused?.let { Log.w("Guppy", "no certificate for the classroom: $it") }
    }

    /** The server never sends the usable key. A teacher tablet that has opened it keeps it as long as it is the same. */
    private fun withOwnKey(files: Map<ConfigFile, ByteArray>): Map<ConfigFile, ByteArray> {
        val sent = files[ConfigFile.CLASSROOM]?.let { GoldfishConfig.parse(ConfigFile.CLASSROOM, it).getOrNull() } as? ClassroomConfig ?: return files
        val own = (graph.config.model(ConfigFile.CLASSROOM) as? ClassroomConfig)?.privateKey?.takeIf { it.public == sent.publicKey } ?: return files
        return files + (ConfigFile.CLASSROOM to ClassroomConfig(sent.publicKey, own, sent.lockedKey).toBytes())
    }

    private fun withOwnRules(files: Map<ConfigFile, ByteArray>): Map<ConfigFile, ByteArray> {
        val sent = files[ConfigFile.ANDROID] ?: return files
        val (merged, note) = keepRules(sent, graph.config.raw(ConfigFile.ANDROID), graph.config.secret(OWN_RULES))
        graph.config.putSecret(OWN_RULES, note)
        return files + (ConfigFile.ANDROID to merged)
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
            versions = graph.versions(),
            updates = channel ?: if (device.updates == "testing") "testing" else "stable",
        )
    }

    // --- Apps

    /** Caches and uploaded apps of the school, as far as they answer now. Empty without a pairing. */
    suspend fun appSources(): SchoolNetwork = withContext(Dispatchers.IO) {
        val paired = pairing ?: return@withContext SchoolNetwork()
        val apps = SchoolApps(paired, graph.schoolConnections, ::find)
        val room = checkNotNull(graph.config.settings()).device.room
        try {
            val caches = apps.caches()
            mutex.withLock { if (pairing?.fingerprint == paired.fingerprint && stored.caches != caches) stored = stored.withCaches(caches) }
        } catch (_: ServerException) {
            // The server is off: the caches it named last may be on.
        }
        val uploaded = try {
            apps.uploaded()
        } catch (_: ServerException) {
            null
        }
        SchoolNetwork(apps.reach(stored.caches, room), uploaded, apps::load)
    }

    // --- Pairing by hand

    suspend fun inspect(address: String): Peer = withContext(Dispatchers.IO) { sync().inspect(address) }

    /** [mainPassword]: that of the server. */
    suspend fun pair(peer: Peer, mainPassword: CharArray) {
        mutex.withLock {
            withContext(Dispatchers.IO) { stored = sync().pair(stored, peer, mainPassword) }
            show()
        }
        run()
    }

    /** Also takes `server.json` away, otherwise the next start would pair again. */
    suspend fun unpair() = mutex.withLock {
        endSession()
        channel = null
        refused = null
        withContext(Dispatchers.IO) {
            graph.config.remove(ConfigFile.SERVER)
            stored = ServerState.EMPTY
        }
        show()
    }

    /** The tablet is given back: its files are deleted, and nothing may write them again from memory. */
    fun forget() {
        endSession()
        channel = null
        refused = null
        known = null
        status.value = ServerStatus()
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
            teacher.value = TeacherPass(opened.person.username, key, certificate)
            graph.rights.refresh()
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
        graph.rights.refresh()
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

    private fun find(timeoutMillis: Long): List<FoundServer> {
        val multicast = context.applicationContext.getSystemService(WifiManager::class.java).createMulticastLock("guppy-server")
        multicast.acquire()
        try {
            return SchoolServerFinder().find(timeoutMillis)
        } finally {
            multicast.release()
        }
    }

    private companion object {
        const val STATE = "server-state"
        const val OWN_RULES = "own-rules"
    }
}

/** What the setup says about a tablet stays until the server's android.json says something about it. */
private val OWN_RULES_KEYS = listOf("factory_reset_accounts", "home", "app_sets", "themed_icons")

/**
 * The server decides about the apps, the kiosk and everything else its android.json mentions. What it does not
 * mention, or not any more, is as the setup has left it. So the file of the setup is kept beside the one in use.
 *
 * [sent] was checked before, [here] is the file in use and [note] what the last call returned second. Other rules
 * in use than the ones from here are those of a new setup; the kiosk may have been changed on the tablet itself.
 */
internal fun keepRules(sent: ByteArray, here: ByteArray?, note: ByteArray?): Pair<ByteArray, ByteArray> {
    val last = note?.let { JSONObject(it.decodeToString()) }
    val inUse = JSONObject(here?.decodeToString() ?: "{}")
    val before = fingerprint(inUse)
    val taken = last?.getJSONArray("taken")
    val stillOurs = taken != null && (0 until taken.length()).any { taken.getString(it) == before }
    val own = if (stillOurs) last.getJSONObject("own") else inUse
    val result = JSONObject(sent.decodeToString())
    OWN_RULES_KEYS.filter { !result.has(it) && own.has(it) }.forEach { result.put(it, own.get(it)) }
    // Both: the tablet may be switched off before the new one is stored.
    val files = JSONArray(listOf(before, fingerprint(result)).drop(if (stillOurs) 0 else 1))
    return result.toString().toByteArray() to JSONObject().put("own", own).put("taken", files).toString().toByteArray()
}

private fun fingerprint(file: JSONObject): String {
    val rules = OWN_RULES_KEYS.joinToString("\n") { file.opt(it)?.toString().orEmpty() }
    return MessageDigest.getInstance("SHA-256").digest(rules.toByteArray()).joinToString("") { "%02x".format(it) }
}

/** A sentence for "Geräte-Einrichtung" and the sign-in. */
fun ServerProblem.text(): Int = when (this) {
    ServerProblem.UNREACHABLE -> R.string.server_unreachable
    ServerProblem.NOT_FOUND -> R.string.server_not_found
    ServerProblem.WRONG_CERTIFICATE -> R.string.server_wrong_certificate
    ServerProblem.WRONG_KEY -> R.string.server_wrong_key
    ServerProblem.TWO_SERVERS -> R.string.server_two
    ServerProblem.WRONG_PASSWORD -> R.string.server_wrong_password
    ServerProblem.NAME_TAKEN -> R.string.server_name_taken
    ServerProblem.NO_SCHOOL_KEY -> R.string.server_no_school_key
    ServerProblem.TOO_MANY_ATTEMPTS -> R.string.server_too_many
    ServerProblem.NOT_PAIRED -> R.string.server_not_paired
    ServerProblem.SIGNED_OUT -> R.string.drive_closed
    ServerProblem.DENIED, ServerProblem.BAD_ANSWER -> R.string.server_refused
    ServerProblem.NO_SERVER -> R.string.server_no_role
    ServerProblem.BAD_SETTINGS -> R.string.server_bad_settings
}
