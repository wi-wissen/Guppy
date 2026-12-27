// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.ConfigResult
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.Proxy
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/** What went wrong with the school server, as a sentence for people. Never with a password or a token in it. */
public class ServerException(public val code: Code, public val en: String, public val de: String) : IOException(en) {
    public enum class Code {
        /** No answer; try again later. */
        UNREACHABLE,

        /** No school server in the network, or none that holds the school's key. */
        NOT_FOUND,

        /** Another certificate than the paired one. */
        WRONG_SERVER,

        /** The server does not know this tablet (any more): pair again. */
        NOT_PAIRED,

        /** Too many failed attempts; it refuses for some minutes. */
        BLOCKED,

        /** The session is over: sign in again. */
        SIGNED_OUT,

        /** The server refused. */
        REFUSED,

        /** An answer that cannot be used. Nothing was changed. */
        BAD_ANSWER,
    }

    public fun text(german: Boolean): String = if (german) de else en
}

/** The pairing with the school server. Holds a secret: keep [toJson] encrypted. */
public class ServerPairing internal constructor(
    public val name: String,
    public val address: String,
    /** SHA-256 of the server's certificate, its identity. */
    public val fingerprint: String,
    internal val token: String,
    internal val port: Int = SchoolServer.PORT,
) {
    /** "ABCD EFGH IJKL MNOP", to compare with what the server shows. */
    public val code: String get() = shortCode(fingerprint)

    public fun toJson(): String = Json.write(
        linkedMapOf("name" to name, "address" to address, "fingerprint" to fingerprint, "token" to token, "port" to port),
    )

    internal fun at(address: String) = ServerPairing(name, address, fingerprint, token, port)

    override fun toString(): String = "ServerPairing($name, $address, $code, <hidden>)"

    public companion object {
        /** null: not what [toJson] wrote. */
        public fun parse(json: String): ServerPairing? {
            val data = try { Json.parse(json) as? Map<*, *> } catch (_: ProtocolException) { null } ?: return null
            fun text(key: String) = (data[key] as? String)?.takeIf { it.isNotEmpty() }
            return ServerPairing(
                data["name"] as? String ?: "", text("address") ?: return null,
                text("fingerprint")?.takeIf(FINGERPRINT::matches) ?: return null, text("token") ?: return null,
                (data["port"] as? Long)?.toInt()?.takeIf { it in 1..65535 } ?: return null,
            )
        }

        internal val FINGERPRINT = Regex("[0-9a-f]{64}")

        /** Base32 of the first 80 bits, as Goldfish OS shows it. */
        internal fun shortCode(fingerprint: String): String {
            val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
            val bits = fingerprint.take(20).map { it.digitToInt(16).toString(2).padStart(4, '0') }.joinToString("")
            return bits.chunked(5).map { alphabet[it.toInt(2)] }.joinToString("").chunked(4).joinToString(" ")
        }
    }
}

/** What the tablet tells about itself, for the server's list of devices. */
public class TabletReport(
    /** Stays the same for this installation: letters and digits, at most 64. */
    public val deviceId: String,
    public val name: String,
    public val room: String,
    public val number: String,
    public val teacher: Boolean,
    public val vendor: String = "",
    public val model: String = "",
    public val serial: String = "",
    public val cpu: String = "",
    public val ram: String = "",
    public val disk: String = "",
    /** The version of Guppy. */
    public val version: String = "",
    public val updates: String = "",
) {
    init {
        require(deviceId.length in 1..64 && deviceId.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }) { "device id" }
    }
}

/** [pairing]: use and keep this one; it may have a new address, or be another server after a change of the server. */
public class ReportResult internal constructor(
    public val pairing: ServerPairing,
    /** The update channel of the room: "stable", "testing" or a version of Goldfish OS; null: not said. */
    public val updates: String?,
    /** An announced change of the server that did not work out; the tablet stays with the old one. */
    public val changeProblem: ServerException?,
)

public sealed interface SettingsResult {
    /** The server hands out no settings. */
    public data object NotDistributed : SettingsResult

    /** Nothing has changed since [SettingsResult.Changed.state]. */
    public data object Unchanged : SettingsResult

    /**
     * Apply [files] all together, then keep [state]. They hold only what is new; each has passed the checks of
     * :config. They contain secrets (Wi-Fi, school key, hash of the admin password).
     */
    public class Changed internal constructor(
        public val files: Map<ConfigFile, ByteArray>,
        /** The picture of desktop.json when that is among [files]. */
        public val wallpaper: ByteArray?,
        /** For the next [SchoolServer.settings]; no secrets. */
        public val state: String,
    ) : SettingsResult
}

public enum class PersonRole { PUPIL, TEACHER, ADMIN }

/** A folder of the signed-in person: smb://[ServerPairing.address]/[share]. */
public data class ServerDrive(val name: String, val share: String)

/** A person signed in on this tablet, until sign-out or midnight. Keep it in memory only. */
public class ServerSession internal constructor(
    internal val token: String,
    public val username: String,
    public val displayName: String,
    public val role: PersonRole,
    public val drives: List<ServerDrive>,
) {
    override fun toString(): String = "ServerSession($username, $role, <hidden>)"
}

public sealed interface SignInResult {
    public class SignedIn internal constructor(public val session: ServerSession) : SignInResult

    /** Signed in with a first password: [SchoolServer.setPassword] before anything else. */
    public class PasswordDue internal constructor(public val session: ServerSession) : SignInResult

    /** Wrong username or password. */
    public data object Wrong : SignInResult

    /** Too many wrong attempts on this tablet. */
    public data class Locked(val seconds: Int) : SignInResult
}

/**
 * The client for the school server of Goldfish OS (HTTPS on port 47110, server/goldfish_server.py). The server has
 * a certificate of its own making; the pairing pins its SHA-256 fingerprint, and nothing is sent to a server with
 * another one. Every function blocks: call it on a background thread. All throw [ServerException].
 *
 * Without a school server everything else works; it only adds.
 */
public class SchoolServer(private val tablet: TabletReport) {
    internal constructor(tablet: TabletReport, loopback: Boolean, port: Int) : this(tablet) {
        this.loopback = loopback
        this.port = port
    }

    private var loopback = false
    private var port = PORT

    // --- Finding and pairing

    private class Server(val name: String, val address: String, val port: Int)

    /** The announced devices with the role "server". */
    private fun discover(millis: Long = 4000): List<Server> {
        val found = LinkedHashMap<String, Server>()
        ServiceFinder(listOf("_goldfish-server", "_tcp", "local"), { it.length <= 63 }, { service ->
            if ("server" in service.text["roles"].orEmpty().split(",")) {
                val name = (service.text["name"] ?: service.name).lowercase()
                synchronized(found) { if (found.size < 50) found[service.name] = Server(cleanText(name, 63), service.address.hostAddress!!, service.port) }
            }
        }, { }, loopback).use {
            it.start()
            Thread.sleep(millis)
        }
        return synchronized(found) { found.values.toList() }
    }

    /**
     * Finds the school server and pairs with the school's key of server.json (ServerConfig.pairingKey and .server).
     * Both sides prove that they hold it without sending it, bound to the certificate of this connection.
     */
    public fun pair(pairingKey: String, serverName: String? = null): ServerPairing {
        val servers = discover().filter { serverName == null || it.name == serverName }
        if (servers.isEmpty()) {
            throw ServerException(
                ServerException.Code.NOT_FOUND,
                if (serverName == null) "No school server was found in the network." else "The school server $serverName was not found in the network.",
                if (serverName == null) "Im Netzwerk wurde kein Schulserver gefunden." else "Der Schulserver $serverName wurde im Netzwerk nicht gefunden.",
            )
        }
        var last: ServerException? = null
        val proved = servers.mapNotNull { server ->
            try { startProof(server, pairingKey) } catch (error: ServerException) { last = error; null }
        }
        val proof = proved.firstOrNull() ?: throw last!!
        if (proved.size > 1) {
            val names = proved.joinToString { it.server.name }
            throw ServerException(
                ServerException.Code.REFUSED,
                "Two school servers hold the school's key ($names). Nothing was paired: switch the role off on one of them.",
                "Zwei Schulserver haben den Schlüssel der Schule ($names). Es wurde nichts verbunden: Auf einem davon die Rolle ausschalten.",
            )
        }
        return finishProof(proof, pairingKey)
    }

    /** For the load test: without looking for the server. */
    internal fun pairAt(address: String, port: Int, pairingKey: String): ServerPairing =
        finishProof(startProof(Server("", address, port), pairingKey), pairingKey)

    private class Proof(val server: Server, val fingerprint: String, val nonce: String, val serverNonce: String)

    private fun startProof(server: Server, key: String): Proof {
        val fingerprint = fingerprintAt(server.address, server.port)
        val nonce = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        val answer = call(server.address, server.port, fingerprint, "POST", "/v1/key/start", mapOf("device_nonce" to nonce))
        if (answer.status == 404) throw noKey(server)
        paired(answer)
        val serverNonce = answer.text("server_nonce")
        val expected = keyMac(key, "server", fingerprint, nonce, serverNonce)
        if (!MessageDigest.isEqual(expected.toByteArray(), answer.text("proof").toByteArray())) throw noKey(server)
        return Proof(server, fingerprint, nonce, serverNonce)
    }

    private fun finishProof(proof: Proof, key: String): ServerPairing {
        val answer = call(
            proof.server.address, proof.server.port, proof.fingerprint, "POST", "/v1/key/finish",
            mapOf(
                "device_nonce" to proof.nonce, "server_nonce" to proof.serverNonce, "device_id" to tablet.deviceId, "name" to tablet.name,
                "proof" to keyMac(key, "device", proof.fingerprint, proof.nonce, proof.serverNonce, tablet.deviceId),
            ),
        )
        paired(answer)
        val token = answer.text("token").takeIf { it.length in 1..1000 } ?: throw badAnswer()
        return ServerPairing(cleanText(answer.data["name"], 63), proof.server.address, proof.fingerprint, token, proof.server.port)
    }

    private fun noKey(server: Server) = ServerException(
        ServerException.Code.NOT_FOUND, "${server.name} does not hold the school's pairing key. Nothing was paired.",
        "${server.name} hat nicht den Verbindungsschlüssel der Schule. Es wurde nichts verbunden.",
    )

    private fun paired(answer: Answer) {
        if (answer.status == 429) throw ServerException(
            ServerException.Code.BLOCKED, "Too many failed attempts: the server refuses for a few minutes.",
            "Zu viele Fehlversuche: Der Server lehnt für einige Minuten ab.",
        )
        if (answer.status != 200) throw ServerException(
            ServerException.Code.REFUSED, "The server refused the pairing.", "Der Server hat das Verbinden abgelehnt.",
        )
    }

    // --- Reports

    /** At the start and now and then: the tablet appears in the server's list. */
    public fun report(pairing: ServerPairing): ReportResult {
        var current = pairing
        val answer = try {
            sendReport(current)
        } catch (error: ServerException) {
            if (error.code != ServerException.Code.UNREACHABLE && error.code != ServerException.Code.WRONG_SERVER) throw error
            // Not at its address: find it again by its certificate.
            current = findAgain(pairing) ?: throw error
            sendReport(current)
        }
        if (answer.status == 401) throw notPaired()
        if (answer.status != 200) throw refused(answer)
        val updates = (answer.data["updates"] as? String)?.takeIf(UPDATES::matches)
        val change = answer.data["change"] as? Map<*, *>
        val address = change?.get("address") as? String
        val fingerprint = (change?.get("fingerprint") as? String)?.lowercase()
        if (address == null || fingerprint == null || fingerprint == current.fingerprint) return ReportResult(current, updates, null)
        return try {
            ReportResult(follow(current, address, fingerprint), updates, null)
        } catch (error: ServerException) {
            ReportResult(current, updates, error)
        }
    }

    private fun sendReport(pairing: ServerPairing) = call(pairing, "POST", "/v1/report", linkedMapOf(
        "device_id" to tablet.deviceId, "name" to tablet.name, "room" to tablet.room, "number" to tablet.number,
        "roles" to if (tablet.teacher) "teacher" else "", "mac_wired" to "", "mac_wireless" to "",
        "ip_addresses" to ownAddresses(), "vendor" to tablet.vendor, "model" to tablet.model, "serial" to tablet.serial,
        "cpu" to tablet.cpu, "ram" to tablet.ram, "disk" to tablet.disk, "image_version" to tablet.version, "updates" to tablet.updates,
    ))

    private fun ownAddresses(): String = try {
        java.net.NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.asSequence() }.filterIsInstance<Inet4Address>().joinToString(" ") { it.hostAddress!! }
    } catch (_: IOException) {
        ""
    }

    private fun findAgain(pairing: ServerPairing): ServerPairing? =
        discover().sortedBy { it.name != pairing.name }.firstOrNull { server ->
            try { fingerprintAt(server.address, server.port) == pairing.fingerprint } catch (_: ServerException) { false }
        }?.let { pairing.at(it.address) }

    /** Only if the new server has the announced certificate and knows this tablet; otherwise the old one stays. */
    private fun follow(pairing: ServerPairing, address: String, fingerprint: String): ServerPairing {
        if (!ADDRESS.matches(address) || !ServerPairing.FINGERPRINT.matches(fingerprint)) throw badAnswer()
        val info = call(address, pairing.port, fingerprint, "GET", "/v1/info")
        if (info.status != 200 || "server" !in (info.data["roles"] as? List<*>).orEmpty()) throw ServerException(
            ServerException.Code.REFUSED, "$address is not a school server.", "$address ist kein Schulserver.",
        )
        val new = ServerPairing(cleanText(info.data["name"], 63), address, fingerprint, pairing.token, pairing.port)
        if (sendReport(new).status != 200) throw ServerException(
            ServerException.Code.REFUSED, "The new server does not know this device.", "Der neue Server kennt dieses Gerät nicht.",
        )
        return new
    }

    // --- Settings

    /** The settings of the school that are new since [state] ([SettingsResult.Changed.state] of the last time). */
    public fun settings(pairing: ServerPairing, state: String? = null): SettingsResult {
        val before = try { state?.let(Json::parse) as? Map<*, *> } catch (_: ProtocolException) { null }.orEmpty()
        // The ETag of another server means nothing here.
        val etag = (before["etag"] as? String)?.takeIf { before["fingerprint"] == pairing.fingerprint && ETAG.matches(it) }
        val answer = call(pairing, "GET", "/v1/settings", etag = etag)
        when (answer.status) {
            200 -> Unit
            304 -> return SettingsResult.Unchanged
            401 -> throw notPaired()
            404 -> return SettingsResult.NotDistributed
            else -> throw refused(answer)
        }
        val files = LinkedHashMap<ConfigFile, ByteArray>()
        for ((topic, data) in answer.data["files"] as? Map<*, *> ?: throw badAnswer()) {
            val file = DISTRIBUTED.firstOrNull { it.fileName == "$topic.json" } ?: continue
            files[file] = Json.write(data).toByteArray()
        }
        val picture = (answer.data["wallpaper"] as? String)?.takeIf(ServerPairing.FINGERPRINT::matches)
        val hashes = files.mapValues { (file, data) -> hash(data + if (file == ConfigFile.DESKTOP) picture.orEmpty().toByteArray() else ByteArray(0)) }
        val applied = before["applied"] as? Map<*, *>
        val changed = files.filterKeys { applied?.get(it.fileName) != hashes[it] }
        for ((file, data) in changed) {
            val result = GoldfishConfig.parse(file, data)
            if (result is ConfigResult.Invalid) {
                val problem = result.problems.first()
                throw ServerException(ServerException.Code.BAD_ANSWER, "Settings of the server: ${problem.text(false)}", "Einstellungen des Servers: ${problem.text(true)}")
            }
        }
        val wallpaper = if (ConfigFile.DESKTOP in changed && picture != null) wallpaper(pairing, picture) else null
        val next = Json.write(linkedMapOf(
            "fingerprint" to pairing.fingerprint, "etag" to answer.etag?.takeIf(ETAG::matches), "applied" to hashes.mapKeys { it.key.fileName },
        ))
        return SettingsResult.Changed(changed, wallpaper, next)
    }

    private fun wallpaper(pairing: ServerPairing, sha: String): ByteArray {
        val (status, data, _) = raw(pairing.address, pairing.port, pairing.fingerprint, "GET", "/v1/settings/wallpaper", null, pairing.token, null, MAX_WALLPAPER)
        if (status != 200 || hash(data) != sha) throw ServerException(
            ServerException.Code.BAD_ANSWER, "The wallpaper did not arrive intact.", "Das Hintergrundbild ist nicht vollständig angekommen.",
        )
        return data
    }

    // --- Persons

    public fun signIn(pairing: ServerPairing, username: String, password: String): SignInResult {
        val answer = call(pairing, "POST", "/v1/account/signin", mapOf("username" to username, "password" to password))
        return when (answer.status) {
            200 -> if (answer.data["state"] == "change") SignInResult.PasswordDue(session(answer)) else SignInResult.SignedIn(session(answer))
            403 -> SignInResult.Wrong
            423 -> SignInResult.Locked(((answer.data["seconds"] as? Long) ?: 300).coerceIn(1, 3600).toInt())
            401 -> throw notPaired()
            else -> throw refused(answer)
        }
    }

    private fun session(answer: Answer, old: ServerSession? = null) = ServerSession(
        old?.token ?: answer.text("session").ifEmpty { throw badAnswer() },
        old?.username ?: cleanText(answer.data["username"], 64),
        old?.displayName ?: cleanText(answer.data["display_name"], 100),
        old?.role ?: PersonRole.entries.firstOrNull { it.name.lowercase() == answer.data["role"] } ?: throw badAnswer(),
        (answer.data["drives"] as? List<*>).orEmpty().take(100).filterIsInstance<Map<*, *>>().mapNotNull { drive ->
            val share = drive["share"] as? String
            if (share == null || !SHARE.matches(share)) null else ServerDrive(cleanText(drive["name"], 64).ifEmpty { share }, share)
        },
    )

    /**
     * Sets the own password after [SignInResult.PasswordDue]. Returns the session to go on with. A password the
     * server finds too weak: [ServerException] with its sentence.
     */
    public fun setPassword(pairing: ServerPairing, session: ServerSession, newPassword: String): ServerSession {
        val answer = call(pairing, "POST", "/v1/account/password", mapOf("session" to session.token, "new_password" to newPassword))
        if (answer.status == 400 && answer.data["error"] == "weak") {
            // The server has this sentence in German only.
            val reason = cleanText(answer.data["message"], 200)
            throw ServerException(ServerException.Code.REFUSED, "The server does not take this password: $reason", reason)
        }
        person(answer)
        return session(answer, session)
    }

    public fun signOut(pairing: ServerPairing, session: ServerSession) {
        call(pairing, "POST", "/v1/account/signout", mapOf("session" to session.token))
    }

    /**
     * The permission for the classroom until midnight: a new key of this tablet, signed by the server. Only for
     * [PersonRole.TEACHER]. [schoolPublicKey]: SchoolKey.publicKeyLine() of the school's key on this tablet; a
     * certificate of another key would be of no use.
     */
    public fun classroomPermission(pairing: ServerPairing, session: ServerSession, schoolPublicKey: String): TeacherPermission.WithCertificate {
        val key = DeviceKey.generate()
        val answer = call(pairing, "POST", "/v1/classroom/certificate", mapOf("session" to session.token, "public_key" to key.publicKeyLine))
        if (answer.status == 404) throw ServerException(
            ServerException.Code.REFUSED, "The school server has no classroom.json.", "Auf dem Schulserver fehlt classroom.json.",
        )
        person(answer)
        return try {
            TeacherPermission.WithCertificate(key, answer.text("certificate"), schoolPublicKey)
        } catch (_: IllegalArgumentException) {
            throw ServerException(
                ServerException.Code.BAD_ANSWER, "The permission of the server does not fit this school's key.",
                "Die Berechtigung des Servers passt nicht zum Schlüssel dieser Schule.",
            )
        }
    }

    private fun person(answer: Answer) {
        when (answer.status) {
            200 -> Unit
            401 -> throw ServerException(ServerException.Code.SIGNED_OUT, "Sign in again.", "Bitte neu anmelden.")
            403 -> throw ServerException(ServerException.Code.REFUSED, "Only for teachers.", "Nur für Lehrkräfte.")
            else -> throw refused(answer)
        }
    }

    // --- HTTPS

    private class Answer(val status: Int, val data: Map<*, *>, val etag: String?) {
        fun text(key: String): String = data[key] as? String ?: ""
    }

    private fun call(pairing: ServerPairing, method: String, path: String, body: Map<String, Any?>? = null, etag: String? = null) =
        call(pairing.address, pairing.port, pairing.fingerprint, method, path, body, pairing.token, etag)

    private fun call(
        address: String, port: Int, fingerprint: String, method: String, path: String, body: Map<String, Any?>? = null,
        token: String? = null, etag: String? = null,
    ): Answer {
        val (status, data, newEtag) = raw(address, port, fingerprint, method, path, body, token, etag, MAX_ANSWER)
        val json = try {
            if (data.isEmpty()) emptyMap<String, Any?>() else Json.parse(data.decodeToString()) as? Map<*, *>
        } catch (_: ProtocolException) {
            null
        }
        if (json == null && status == 200) throw badAnswer()
        return Answer(status, json.orEmpty(), newEtag)
    }

    private fun raw(
        address: String, port: Int, fingerprint: String, method: String, path: String, body: Map<String, Any?>?,
        token: String?, etag: String?, limit: Int,
    ): Triple<Int, ByteArray, String?> {
        val host = if (':' in address) "[$address]" else address
        val connection = try {
            URI("https://$host:$port$path").toURL().openConnection(Proxy.NO_PROXY) as HttpsURLConnection
        } catch (_: java.net.URISyntaxException) {
            throw badAnswer()
        }
        val pin = Pin(fingerprint)
        try {
            connection.sslSocketFactory = context(pin).socketFactory
            // The identity is the pinned certificate, whatever name or address leads there.
            connection.setHostnameVerifier { _, session -> fingerprint(session.peerCertificates[0].encoded) == fingerprint }
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 8000
            connection.readTimeout = 15_000
            connection.requestMethod = method
            connection.setRequestProperty("Connection", "close")
            connection.setRequestProperty("User-Agent", "goldfish")
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            etag?.let { connection.setRequestProperty("If-None-Match", it) }
            if (body != null) {
                val data = Json.write(body).toByteArray()
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setFixedLengthStreamingMode(data.size)
                connection.outputStream.use { it.write(data) }
            }
            val status = connection.responseCode
            val stream = if (status >= 400) connection.errorStream else if (status == 304) null else connection.inputStream
            val out = ByteArrayOutputStream()
            stream?.use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (out.size() + count > limit) throw badAnswer()
                    out.write(buffer, 0, count)
                }
            }
            return Triple(status, out.toByteArray(), connection.getHeaderField("ETag"))
        } catch (error: ServerException) {
            throw error
        } catch (_: IOException) {
            if (pin.other) throw ServerException(
                ServerException.Code.WRONG_SERVER, "$address is not the paired server (another certificate).",
                "$address ist nicht der verbundene Server (anderes Zertifikat).",
            )
            throw unreachable(address)
        } finally {
            connection.disconnect()
        }
    }

    /** The fingerprint of the certificate at [address]; nothing is sent, and nothing is trusted because of it. */
    private fun fingerprintAt(address: String, port: Int): String {
        val seen = Pin(null)
        try {
            java.net.Socket(Proxy.NO_PROXY).use { plain ->
                plain.connect(java.net.InetSocketAddress(address, port), 8000)
                plain.soTimeout = 8000
                (context(seen).socketFactory.createSocket(plain, address, port, true) as SSLSocket).use { it.startHandshake() }
            }
        } catch (_: IOException) {
            // The handshake ends as soon as the certificate has been seen.
        }
        return seen.seen ?: throw unreachable(address)
    }

    /** Trusts the certificate with the SHA-256 [pinned] and no other; without one it only looks and trusts none. */
    private class Pin(private val pinned: String?) : X509TrustManager {
        @Volatile var seen: String? = null
        @Volatile var other = false

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            seen = fingerprint(chain[0].encoded)
            if (seen != pinned) {
                other = true
                throw CertificateException("another certificate")
            }
        }

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException("no clients")
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private fun context(pin: Pin): SSLContext = try {
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(pin), null) }
    } catch (error: java.security.GeneralSecurityException) {
        throw SSLException(error)
    }

    internal companion object {
        const val PORT = 47110
        private const val MAX_ANSWER = 1024 * 1024
        private const val MAX_WALLPAPER = GoldfishConfig.MAX_WALLPAPER_BYTES
        private val ADDRESS = Regex("[A-Za-z0-9][A-Za-z0-9.:%-]{0,252}")
        private val ETAG = Regex("\"[A-Za-z0-9]{1,64}\"")
        private val SHARE = Regex("[A-Za-z0-9._ -]{1,80}")
        private val UPDATES = Regex("stable|testing|[0-9]{4}\\.[0-9]{2}\\.[0-9]{2}\\.[1-9][0-9]*")

        /** What a tablet takes; apps.json and rooms.json are for Goldfish OS. Never device.json and server.json. */
        private val DISTRIBUTED = listOf(ConfigFile.NETWORK, ConfigFile.DESKTOP, ConfigFile.NETDRIVES, ConfigFile.CLASSROOM, ConfigFile.ADMIN)

        private fun hash(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        private fun fingerprint(der: ByteArray) = hash(der)

        /** key_mac() of goldfish_server.py. */
        fun keyMac(key: String, vararg parts: String): String {
            val secret = try {
                Base64.getDecoder().decode(key.trim())
            } catch (_: IllegalArgumentException) {
                throw ServerException(ServerException.Code.REFUSED, "The pairing key is damaged.", "Der Verbindungsschlüssel ist beschädigt.")
            }
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret, "HmacSHA256")) }
            return mac.doFinal((listOf("goldfish-server-key-v1") + parts).joinToString("|").toByteArray()).joinToString("") { "%02x".format(it) }
        }

        private fun badAnswer() = ServerException(
            ServerException.Code.BAD_ANSWER, "The answer of the server cannot be used.", "Die Antwort des Servers ist nicht brauchbar.",
        )

        private fun notPaired() = ServerException(
            ServerException.Code.NOT_PAIRED, "The server does not know this device.", "Der Server kennt dieses Gerät nicht.",
        )

        private fun refused(answer: Answer) = ServerException(
            ServerException.Code.REFUSED, "The server refused (${answer.status}).", "Der Server hat abgelehnt (${answer.status}).",
        )

        private fun unreachable(address: String) = ServerException(
            ServerException.Code.UNREACHABLE, "The server $address cannot be reached.", "Der Server $address ist nicht erreichbar.",
        )
    }
}
