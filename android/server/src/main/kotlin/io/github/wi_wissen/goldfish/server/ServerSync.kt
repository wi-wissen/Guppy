// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.server

import io.github.wi_wissen.goldfish.config.AdminConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.CryptHash
import io.github.wi_wissen.goldfish.config.DesktopConfig
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.config.Problem
import io.github.wi_wissen.goldfish.config.ServerConfig
import io.github.wi_wissen.goldfish.config.Versions
import io.github.wi_wissen.goldfish.config.Wallpaper
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest
import java.security.SecureRandom

/** What the server's list of devices shows about this tablet. Unknown: empty. */
public data class Inventory(
    val room: String,
    val number: String,
    val teacher: Boolean = false,
    val model: String = "",
    val vendor: String = "",
    val serial: String = "",
    /** Of this app, for example "Guppy 0.1.0". */
    val version: String = "",
    /** More about it, and about Android. A server that does not know the fields leaves them out. */
    val versions: Versions = Versions.NONE,
    /** "stable" or "testing". */
    val updates: String = "",
    val macWireless: String = "",
    val ipAddresses: List<String> = emptyList(),
    val cpu: String = "",
    val ram: String = "",
    val disk: String = "",
)

/** Changed settings of the school server. Apply them, then keep [ServerState.applied]. */
public class SettingsUpdate internal constructor(
    /** Checked with [GoldfishConfig]. Files that are missing here stay as they are. */
    public val files: Map<ConfigFile, ByteArray>,
    /** The picture desktop.json names. Null: desktop.json is not among [files], or names none. */
    public val wallpaper: ByteArray?,
    /**
     * The server's admin password has changed: its crypt(3) hash, for [CryptHash.verify]. Null: keep the password
     * this tablet has, also when the server's hash is of a kind [CryptHash] does not support
     * ([ServerState.keepsOldPassword]).
     */
    public val adminPasswordHash: String?,
    /** The same for the main password. Each hash replaces only its own password. */
    public val mainPasswordHash: String?,
    internal val fingerprint: String,
    internal val etag: String?,
    internal val hashes: Map<String, String>,
) {
    override fun toString(): String = "SettingsUpdate(${files.keys}${if (adminPasswordHash != null) ", admin password" else ""}${if (mainPasswordHash != null) ", main password" else ""})"
}

public class SyncResult internal constructor(
    /** Keep it, whatever [problem] says: a new address may be in it. */
    public val state: ServerState,
    public val problem: ServerException?,
    /** The update channel for the room of this tablet: "stable", "testing", or null: decide yourself. */
    public val updates: String?,
    public val settings: SettingsUpdate?,
    /** The server knows this tablet under its name of now. */
    public val reported: Boolean = false,
)

/** The tablet's side of pairing, report and settings: goldfish-server-client of Goldfish OS. */
public class ServerSync(
    private val device: DeviceIdentity,
    private val connections: Connections = Connections(),
    private val finder: ServerFinder,
) {
    private val random = SecureRandom()

    // --- Pairing by hand

    /** The certificate at an address a person has typed or chosen. Sends nothing. */
    public fun inspect(address: String): Peer = Peer(address.trim(), Channel.fingerprintAt(address.trim(), connections))

    /** Pairs with exactly the [peer] whose code the person has compared. Overwrites [mainPassword], that of the server. */
    public fun pair(state: ServerState, peer: Peer, mainPassword: CharArray): ServerState {
        try {
            val answer = Channel(peer.address, peer.fingerprint, connections = connections).post(
                "/v1/pair", jsonOf("password" to String(mainPassword), "device_id" to device.id, "name" to device.name),
            )
            return state.with(paired(peer.address, peer.fingerprint, answer, ServerProblem.WRONG_PASSWORD))
        } finally {
            mainPassword.fill('\u0000')
        }
    }

    private fun paired(address: String, fingerprint: String, answer: Answer, refused: ServerProblem): Pairing {
        when (answer.status) {
            200 -> Unit
            403 -> throw ServerException(refused)
            429 -> throw ServerException(ServerProblem.TOO_MANY_ATTEMPTS)
            else -> throw ServerException(ServerProblem.BAD_ANSWER, "HTTP ${answer.status}")
        }
        if ("server" !in answer.json.texts("roles")) throw ServerException(ServerProblem.NO_SERVER)
        val token = answer.json.text("token")?.takeIf(TOKEN::matches) ?: throw ServerException(ServerProblem.BAD_ANSWER, "no token")
        return Pairing(address, fingerprint, shown(answer.json.text("name"), 63), token)
    }

    // --- Pairing with the school's key

    private class Proved(val address: String, val fingerprint: String, val nonce: String, val serverNonce: String)

    private fun pairWithKey(config: ServerConfig): Pairing {
        val candidates = finder.find(FIND_MILLIS).filter {
            "server" in it.roles && (config.server == null || it.name.lowercase() == config.server)
        }
        if (candidates.isEmpty()) throw ServerException(ServerProblem.NOT_FOUND)
        // Every server is asked, by all its addresses. The same certificate twice is one server.
        val proved = LinkedHashMap<String, Proved>()
        var last: ServerException? = null
        for (server in candidates) {
            for (address in server.addresses) {
                try {
                    val found = startProof(address, config.pairingKey)
                    proved.putIfAbsent(found.fingerprint, found)
                    break
                } catch (error: ServerException) {
                    last = error
                    if (error.problem != ServerProblem.UNREACHABLE) break
                }
            }
        }
        if (proved.size > 1) throw ServerException(ServerProblem.TWO_SERVERS)
        val server = proved.values.singleOrNull() ?: throw last ?: ServerException(ServerProblem.NOT_FOUND)
        val answer = Channel(server.address, server.fingerprint, connections = connections).post(
            "/v1/key/finish",
            jsonOf(
                "device_nonce" to server.nonce, "server_nonce" to server.serverNonce, "device_id" to device.id, "name" to device.name,
                "proof" to keyMac(config.pairingKey, "device", server.fingerprint, server.nonce, server.serverNonce, device.id),
            ),
        )
        return paired(server.address, server.fingerprint, answer, ServerProblem.WRONG_KEY)
    }

    /** The server proves first that it holds the key; only then this tablet does. */
    private fun startProof(address: String, key: String): Proved {
        val fingerprint = Channel.fingerprintAt(address, connections)
        val nonce = hex(ByteArray(16).also(random::nextBytes))
        val answer = Channel(address, fingerprint, connections = connections).post("/v1/key/start", jsonOf("device_nonce" to nonce))
        when (answer.status) {
            200 -> Unit
            404 -> throw ServerException(ServerProblem.WRONG_KEY, "the server has none")
            429 -> throw ServerException(ServerProblem.TOO_MANY_ATTEMPTS)
            else -> throw ServerException(ServerProblem.BAD_ANSWER, "HTTP ${answer.status}")
        }
        val serverNonce = answer.json.text("server_nonce").orEmpty()
        val expected = keyMac(key, "server", fingerprint, nonce, serverNonce)
        if (!MessageDigest.isEqual(answer.json.text("proof").orEmpty().toByteArray(), expected.toByteArray())) {
            throw ServerException(ServerProblem.WRONG_KEY)
        }
        return Proved(address, fingerprint, nonce, serverNonce)
    }

    // --- Report and settings

    /**
     * Pairs if there is a key and no pairing yet, reports this tablet, follows an announced server change and
     * looks for new settings. Never throws: see [SyncResult.problem].
     */
    public fun run(state: ServerState, config: ServerConfig?, inventory: Inventory): SyncResult {
        var now = state
        var updates: String? = null
        var reported = false
        return try {
            var pairing = now.pairing ?: pairWithKey(config ?: return SyncResult(now, null, null, null))
            now = now.with(pairing)
            val report = report(inventory)
            val answer = try {
                Channel(pairing.address, pairing.fingerprint, pairing.token, connections = connections).post("/v1/report", report)
            } catch (error: ServerException) {
                // Another IP address, or another device at the old one.
                pairing = findAgain(pairing) ?: throw error
                now = now.with(pairing)
                Channel(pairing.address, pairing.fingerprint, pairing.token, connections = connections).post("/v1/report", report)
            }
            check(answer)
            reported = true
            updates = answer.json.text("updates")?.takeIf { it == "stable" || it == "testing" }
            var problem: ServerException? = null
            (answer.json["change"] as? JsonObject)?.let { change ->
                try {
                    pairing = follow(pairing, change, report)
                    now = now.with(pairing)
                } catch (error: ServerException) {
                    problem = error // stays with the old server
                }
            }
            SyncResult(now, problem, updates, settings(now, pairing), reported)
        } catch (error: ServerException) {
            SyncResult(now, error, updates, null, reported)
        }
    }

    /**
     * The certificate with which this tablet proves its name in the classroom: the server signs [publicKeyLine]
     * ("ssh-ed25519 AAAA…") for the name of the last report, so the tablet reports first if there was none.
     * [ServerProblem.NAME_TAKEN]: another device had the name lately. [ServerProblem.NO_SCHOOL_KEY]: try again later.
     */
    public fun hostCertificate(state: ServerState, publicKeyLine: String, inventory: Inventory): String {
        val pairing = state.pairing ?: throw ServerException(ServerProblem.NOT_PAIRED)
        val channel = Channel(pairing.address, pairing.fingerprint, pairing.token, connections = connections)
        fun ask() = channel.post("/v1/classroom/host-certificate", jsonOf("public_key" to publicKeyLine))
        var answer = ask()
        if (answer.status == 400) {
            check(channel.post("/v1/report", report(inventory)))
            answer = ask()
        }
        when (answer.status) {
            404 -> throw ServerException(ServerProblem.NO_SCHOOL_KEY)
            409 -> throw ServerException(ServerProblem.NAME_TAKEN)
            else -> check(answer)
        }
        return answer.json.text("certificate") ?: throw ServerException(ServerProblem.BAD_ANSWER, "no certificate")
    }

    private fun check(answer: Answer) {
        when (answer.status) {
            200 -> Unit
            401 -> throw ServerException(ServerProblem.NOT_PAIRED)
            404 -> throw ServerException(ServerProblem.NO_SERVER)
            else -> throw ServerException(ServerProblem.BAD_ANSWER, "HTTP ${answer.status}")
        }
    }

    private fun report(inventory: Inventory): JsonObject = jsonOf(
        *inventory.versions.toMap().toList().toTypedArray(),
        "device_id" to device.id,
        "name" to device.name,
        "room" to inventory.room,
        "number" to inventory.number,
        "roles" to if (inventory.teacher) "teacher" else "",
        "mac_wired" to "",
        "mac_wireless" to inventory.macWireless,
        "ip_addresses" to inventory.ipAddresses.joinToString(" "),
        "vendor" to inventory.vendor,
        "model" to inventory.model,
        "serial" to inventory.serial,
        "cpu" to inventory.cpu,
        "ram" to inventory.ram,
        "disk" to inventory.disk,
        "image_version" to inventory.version,
        "updates" to inventory.updates,
    )

    private fun findAgain(pairing: Pairing): Pairing? =
        finder.find(FIND_MILLIS).sortedByDescending { it.name == pairing.name }.flatMap { it.addresses }
            .firstOrNull { address ->
                try {
                    Channel.fingerprintAt(address, connections) == pairing.fingerprint
                } catch (_: ServerException) {
                    false
                }
            }?.let(pairing::at)

    /** Only to a server with the announced certificate that knows this tablet's token already. */
    private fun follow(pairing: Pairing, change: JsonObject, report: JsonObject): Pairing {
        val address = change.text("address").orEmpty()
        val fingerprint = change.text("fingerprint").orEmpty()
        if (fingerprint == pairing.fingerprint) return pairing
        if (!ADDRESS.matches(address) || !FINGERPRINT.matches(fingerprint)) throw ServerException(ServerProblem.BAD_ANSWER, "server change")
        val info = Channel(address, fingerprint, connections = connections).get("/v1/info")
        if (info.status != 200 || "server" !in info.json.texts("roles")) throw ServerException(ServerProblem.NO_SERVER, "server change")
        check(Channel(address, fingerprint, pairing.token, connections = connections).post("/v1/report", report))
        return Pairing(address, fingerprint, shown(info.json.text("name"), 63), pairing.token)
    }

    private fun settings(state: ServerState, pairing: Pairing): SettingsUpdate? {
        val channel = Channel(pairing.address, pairing.fingerprint, pairing.token, connections = connections)
        val answer = channel.get("/v1/settings", state.etag)
        // 404: the server does not hand out settings.
        if (answer.status == 304 || answer.status == 404) return null
        check(answer)
        val all = answer.json["files"] as? JsonObject ?: throw ServerException(ServerProblem.BAD_ANSWER, "settings")
        val picture = answer.json.text("wallpaper")
        val files = LinkedHashMap<ConfigFile, ByteArray>()
        val hashes = LinkedHashMap<String, String>()
        val problems = ArrayList<Problem>()
        val changed = LinkedHashMap<ConfigFile, ByteArray>()
        var pictureName: String? = null
        /** The hash if it is new, and this tablet can check it. */
        fun taken(key: String, hash: String?): String? {
            val own = hash?.takeIf(CryptHash::supports)
            hashes[key] = if (own == null) ServerState.NOT_TAKEN else sha256(own.toByteArray())
            return own?.takeIf { state.applied[key] != hashes[key] }
        }
        var adminHash: String? = null
        var mainHash: String? = null
        for (file in DISTRIBUTED) {
            val sent = all[file.fileName.removeSuffix(".json")] as? JsonObject
            // The hash of the main password and the school's key stand beside the files.
            val data = when (file) {
                ConfigFile.ADMIN -> sent?.let { JsonObject(it + listOfNotNull(answer.json["root_hash"]?.let { hash -> "root_hash" to hash })) }
                ConfigFile.CLASSROOM -> (answer.json["school_key"] as? JsonObject)?.let { JsonObject(mapOf("version" to JsonPrimitive(1)) + it) }
                else -> sent
            } ?: continue
            val bytes = data.bytes()
            val result = GoldfishConfig.parse(file, bytes)
            problems += result.problemsOrEmpty
            if (file == ConfigFile.ADMIN) {
                val admin = result.getOrNull() as? AdminConfig.Hashes
                adminHash = taken(file.fileName, admin?.passwordHash)
                mainHash = taken(ServerState.MAIN_PASSWORD, admin?.mainHash)
                continue
            }
            val named = (result.getOrNull() as? DesktopConfig)?.wallpaper
            files[file] = bytes
            hashes[file.fileName] = sha256(bytes + (if (named != null) "|$picture" else "").toByteArray())
            if (state.applied[file.fileName] != hashes[file.fileName]) {
                changed[file] = bytes
                if (named != null) pictureName = named
            }
        }
        if (problems.isNotEmpty()) throw ServerException(ServerProblem.BAD_SETTINGS, problems = problems)
        val wallpaper = if (pictureName == null) null else wallpaper(channel, picture)
        // Also without a change: the new ETag saves the next transfer.
        return SettingsUpdate(changed, wallpaper, adminHash, mainHash, pairing.fingerprint, answer.etag, hashes)
    }

    private fun wallpaper(channel: Channel, expected: String?): ByteArray {
        val answer = channel.get("/v1/settings/wallpaper", limit = GoldfishConfig.MAX_WALLPAPER_BYTES.toLong())
        check(answer)
        if (sha256(answer.body) != expected) throw ServerException(ServerProblem.BAD_ANSWER, "wallpaper is damaged")
        val problems = GoldfishConfig.checkWallpaper(Wallpaper(answer.body.size.toLong(), answer.body.copyOf(minOf(32, answer.body.size))))
        if (problems.isNotEmpty()) throw ServerException(ServerProblem.BAD_SETTINGS, problems = problems)
        return answer.body
    }

    private companion object {
        const val FIND_MILLIS = 4_000L
        val TOKEN = Regex("[A-Za-z0-9_-]{16,200}")
        val ADDRESS = Regex("[A-Za-z0-9][A-Za-z0-9.:]{0,252}")

        /** What of the server's settings means something on a tablet. Older servers do not send "android". */
        val DISTRIBUTED = listOf(
            ConfigFile.ADMIN, ConfigFile.NETWORK, ConfigFile.CLASSROOM, ConfigFile.NETDRIVES, ConfigFile.DESKTOP, ConfigFile.ANDROID,
        )
    }
}
