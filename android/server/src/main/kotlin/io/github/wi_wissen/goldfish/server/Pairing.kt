// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.server

import io.github.wi_wissen.goldfish.config.ConfigFile
import java.security.MessageDigest
import java.util.Base64

/** This tablet as the server lists it. */
public class DeviceIdentity(
    /** Stable for this installation, 1 to 64 letters and digits. For example a hash of a random number made at the setup. */
    public val id: String,
    /** The device name, for example r204-07. */
    public val name: String,
) {
    init {
        require(id.length in 1..64 && id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }) { "not a device ID" }
    }
}

/** A server announced in the network. */
public data class FoundServer(
    /** The device name of the server: TXT "name", or else the name of the service. */
    val name: String,
    /** IP addresses, IPv4 first. */
    val addresses: List<String>,
    /** TXT "roles", separated by commas: "server", "cache". */
    val roles: Set<String>,
)

/** Looks for `_goldfish-server._tcp`. Returns after [find]'s time, with an empty list if there is none. */
public fun interface ServerFinder {
    public fun find(timeoutMillis: Long): List<FoundServer>
}

/** Who answers at an address. Nothing was sent, and nothing is trusted because of it. */
public class Peer internal constructor(public val address: String, public val fingerprint: String) {
    /** 80 bits of the fingerprint to compare, as the server's display shows them: "ABCD EFGH IJKL MNOP". */
    public val code: String get() = shortCode(fingerprint)
}

/** The bond with one school server. Holds the token: store it encrypted. */
public class Pairing internal constructor(
    public val address: String,
    /** SHA-256 of the server's certificate, 64 lower-case hex digits. */
    public val fingerprint: String,
    public val name: String,
    internal val token: String,
) {
    public val code: String get() = shortCode(fingerprint)

    internal fun at(address: String) = Pairing(address, fingerprint, name, token)

    override fun toString(): String = "Pairing($name, $address, <hidden>)"
}

/** Everything this module remembers between two runs. Store it encrypted. */
public class ServerState internal constructor(
    public val pairing: Pairing?,
    internal val etag: String?,
    /** File name to the hash of what was applied last. */
    internal val applied: Map<String, String>,
    /** The caches the server named last: they still help when it is off itself. */
    public val caches: List<KnownCache> = emptyList(),
) {
    /**
     * The server has an admin password or a main password this tablet cannot take over: the one it had before still
     * counts. For a notice in "Geräte-Einrichtung"; known once the settings are [applied].
     */
    public val keepsOldPassword: Boolean get() = listOf(ConfigFile.ADMIN.fileName, MAIN_PASSWORD).any { applied[it] == NOT_TAKEN }

    /** After the app has applied [update]. */
    public fun applied(update: SettingsUpdate): ServerState =
        if (pairing?.fingerprint != update.fingerprint) this else ServerState(pairing, update.etag, update.hashes, caches)

    public fun withCaches(caches: List<KnownCache>): ServerState = ServerState(pairing, etag, applied, caches)

    internal fun with(pairing: Pairing): ServerState =
        // The ETag of another server means nothing; what is applied stays applied.
        ServerState(pairing, etag.takeIf { pairing.fingerprint == this.pairing?.fingerprint }, applied, caches)

    public fun toBytes(): ByteArray = jsonOf(
        "version" to 1,
        "address" to pairing?.address,
        "fingerprint" to pairing?.fingerprint,
        "name" to pairing?.name,
        "token" to pairing?.token,
        "etag" to etag,
        "applied" to applied,
        "caches" to caches.map { mapOf("name" to it.name, "address" to it.address, "fingerprint" to it.fingerprint, "room" to it.room) },
    ).bytes()

    override fun toString(): String = "ServerState($pairing)"

    public companion object {
        internal const val NOT_TAKEN = "not taken"
        internal const val MAIN_PASSWORD = "main password"

        public val EMPTY: ServerState = ServerState(null, null, emptyMap())

        /** Reads [toBytes] back; [EMPTY] for anything else. */
        public fun parse(bytes: ByteArray): ServerState {
            val data = parseObject(bytes) ?: return EMPTY
            val address = data.text("address")
            val fingerprint = data.text("fingerprint")
            val token = data.text("token")
            if (address == null || token == null || fingerprint == null || !FINGERPRINT.matches(fingerprint)) return EMPTY
            val applied = (data["applied"] as? kotlinx.serialization.json.JsonObject)
            return ServerState(
                Pairing(address, fingerprint, data.text("name").orEmpty(), token), data.text("etag"),
                applied.orEmpty().keys.mapNotNull { key -> applied?.text(key)?.let { key to it } }.toMap(),
                data.objects("caches").mapNotNull(SchoolApps::cache),
            )
        }
    }
}

internal val FINGERPRINT = Regex("[0-9a-f]{64}")

internal fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

internal fun sha256(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

/** Base32 of the first ten bytes in groups of four, as short_code of Goldfish OS. */
internal fun shortCode(fingerprint: String): String {
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    val bits = fingerprint.take(20).map { it.digitToInt(16).toString(2).padStart(4, '0') }.joinToString("")
    return bits.chunked(5).map { alphabet[it.toInt(2)] }.joinToString("").chunked(4).joinToString(" ")
}

/** The proof of the pairing key, bound to the certificate: key_mac of Goldfish OS. */
internal fun keyMac(key: String, vararg parts: String): String {
    val mac = javax.crypto.Mac.getInstance("HmacSHA256")
    mac.init(javax.crypto.spec.SecretKeySpec(Base64.getDecoder().decode(key.trim()), "HmacSHA256"))
    return hex(mac.doFinal((listOf("goldfish-server-key-v1") + parts).joinToString("|").toByteArray()))
}
