// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.server

import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/** A cache of the school ("Updates zwischenspeichern"), as the school server names it. */
public data class KnownCache(
    val name: String,
    val address: String,
    /** Of its certificate on port 47110: this is who it is. */
    val fingerprint: String,
    val room: String,
)

/** An APK the school has uploaded to its server. */
public class UploadedApp(
    public val packageName: String,
    public val versionCode: Long,
    public val size: Long,
    public val sha256: String,
)

/** What a cache or the school server sends, while it is being read. */
public class SentFile(
    /** 200, 206, 304, 404 (it may not or cannot have this), 502 (the publisher is silent), 503 (still loading). */
    public val status: Int,
    public val etag: String,
    public val contentRange: String,
    /** For 503: how long to wait before asking again. */
    public val retrySeconds: Long,
    /** -1: unknown. */
    public val length: Long,
    public val content: InputStream,
)

/**
 * A cache that answers. Nothing it sends is trusted because of it: check package, signer and hash as if the file came
 * from anywhere.
 */
public interface AppCache {
    public val name: String

    /**
     * The file at [url], if this cache may load it. The cache hears only the hash of the address.
     * [range] is the value of a Range header. Throws [ServerException].
     */
    public fun <T> get(url: String, etag: String? = null, range: String? = null, use: (SentFile) -> T): T
}

private class PinnedCache(override val name: String, private val channel: Channel) : AppCache {
    override fun <T> get(url: String, etag: String?, range: String?, use: (SentFile) -> T): T =
        channel.open("/android/" + sha256(url.toByteArray()), etag, range, use)
}

/** The apps for tablets on the school server and its caches: docs/ANDROID-APPS.md in goldfish-os. */
public class SchoolApps(
    private val pairing: Pairing,
    /** The caches are in the same network as the server. */
    private val connections: Connections = Connections(),
    private val finder: ServerFinder,
) {
    private val server = Channel(pairing.address, pairing.fingerprint, pairing.token, connections)

    /** The caches of the school. Empty for a server that has none. Throws [ServerException]. */
    public fun caches(): List<KnownCache> {
        val answer = server.get("/v1/caches")
        if (answer.status == 404) return emptyList()
        check(answer)
        return answer.json.objects("caches").mapNotNull(::cache)
    }

    /** Those of [known] that answer now, the one in this [room] first. Never throws. */
    public fun reach(known: List<KnownCache>, room: String): List<AppCache> {
        // Android 11 does not know NAME.local, so the caches are looked for as the server is. Only if one has a name.
        val found by lazy(LazyThreadSafetyMode.NONE) { finder.find(FIND_MILLIS) }
        return known.sortedWith(compareBy({ it.room != room.lowercase() }, { it.name })).take(MAX_CACHES).mapNotNull { cache ->
            val addresses = when {
                cache.fingerprint == pairing.fingerprint -> listOf(pairing.address)
                IP.matches(cache.address) -> listOf(cache.address)
                else -> found.filter { it.name.equals(cache.name, ignoreCase = true) }.flatMap { it.addresses } + cache.address
            }
            addresses.distinct().take(MAX_ADDRESSES).firstNotNullOfOrNull { address -> reach(cache, address) }
        }
    }

    private fun reach(cache: KnownCache, address: String): AppCache? = try {
        // The certificate of the port with the files, vouched for by the one we know.
        val answer = Channel(address, cache.fingerprint, connections = connections).get("/v1/cache")
        val certificate = answer.json.text("certificate")?.takeIf { answer.status == 200 }?.let(::fingerprintOfPem)
        certificate?.let { PinnedCache(cache.name, Channel(address, it, connections = connections, port = CACHE_PORT)) }
    } catch (_: ServerException) {
        null
    }

    /** The APKs of the school itself. Null: this server cannot do that. Throws [ServerException]. */
    public fun uploaded(): List<UploadedApp>? {
        val answer = server.get("/v1/android/apps")
        if (answer.status == 404) return null
        check(answer)
        return answer.json.objects("apps").mapNotNull { app ->
            val version = app.long("version_code")
            val size = app.long("size")
            val hash = app.text("sha256")?.takeIf(FINGERPRINT::matches)
            val name = app.text("package")?.takeIf(PACKAGE::matches)
            if (version == null || size == null || size !in 1..MAX_APK || hash == null || name == null) null else UploadedApp(name, version, size, hash)
        }
    }

    /** Loads [app] into [target] and compares its hash. Throws [ServerException] or an IOException of [target]. */
    public fun load(app: UploadedApp, target: File) {
        server.open("/v1/android/apps/${app.packageName}.apk", null, null) { sent ->
            if (sent.status != 200) throw ServerException(ServerProblem.BAD_ANSWER, "HTTP ${sent.status}")
            target.parentFile?.mkdirs()
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            target.outputStream().use { output ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val count = sent.content.read(buffer)
                    if (count < 0) break
                    written += count
                    if (written > app.size) break
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
            }
            if (written != app.size || hex(digest.digest()) != app.sha256) throw ServerException(ServerProblem.BAD_ANSWER, "app is damaged")
        }
    }

    private fun check(answer: Answer) {
        when (answer.status) {
            200 -> Unit
            401 -> throw ServerException(ServerProblem.NOT_PAIRED)
            else -> throw ServerException(ServerProblem.BAD_ANSWER, "HTTP ${answer.status}")
        }
    }

    internal companion object {
        const val CACHE_PORT = 47111
        const val FIND_MILLIS = 4_000L
        const val MAX_CACHES = 6
        const val MAX_ADDRESSES = 3
        const val MAX_APK = 1024L * 1024 * 1024
        val IP = Regex("[0-9.]+|[0-9A-Fa-f:]*:[0-9A-Fa-f:.]*")
        val ADDRESS = Regex("[A-Za-z0-9][A-Za-z0-9.:-]{0,252}")
        val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

        fun cache(data: JsonObject): KnownCache? {
            val address = data.text("address")?.takeIf(ADDRESS::matches) ?: return null
            val fingerprint = data.text("fingerprint")?.takeIf(FINGERPRINT::matches) ?: return null
            return KnownCache(shown(data.text("name"), 63), address, fingerprint, shown(data.text("room"), 63).lowercase())
        }

        fun fingerprintOfPem(pem: String): String? = try {
            val certificate = CertificateFactory.getInstance("X.509").generateCertificate(pem.byteInputStream()) as? X509Certificate
            certificate?.let { sha256(it.encoded) }
        } catch (_: CertificateException) {
            null
        }
    }
}
