// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.server

import kotlinx.serialization.json.JsonObject
import okhttp3.CipherSuite
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.TlsVersion
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.time.Duration
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

internal const val PORT = 47110
internal const val MAX_ANSWER = 1024 * 1024L

internal class Answer(val status: Int, val etag: String?, val body: ByteArray) {
    /** Empty for anything that is no object: the caller misses its keys then. */
    val json: JsonObject by lazy { parseObject(body) ?: JsonObject(emptyMap()) }
}

/**
 * Requests to the one server with [fingerprint]. The handshake ends before a request is sent if the server
 * shows any other certificate; it proves with the handshake that it holds the key of this one.
 */
internal class Channel(
    private val address: String,
    private val fingerprint: String,
    private val token: String? = null,
    private val connections: Connections,
    private val port: Int = PORT,
) {
    private val client: OkHttpClient by lazy {
        val trust = Pinned(fingerprint)
        val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), SecureRandom()) }
        OkHttpClient.Builder()
            .socketFactory(connections.sockets)
            .dns { connections.lookup(it) }
            .sslSocketFactory(context.socketFactory, trust)
            // The server is known by its certificate, not by the name or address it is reached at.
            .hostnameVerifier { _, session -> (session.peerCertificates.firstOrNull() as? X509Certificate)?.let(::fingerprintOf) == fingerprint }
            .connectionSpecs(listOf(SPEC))
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(Duration.ofSeconds(8))
            .readTimeout(Duration.ofSeconds(20))
            .callTimeout(Duration.ofSeconds(120))
            .build()
    }

    fun get(path: String, etag: String? = null, limit: Long = MAX_ANSWER): Answer = send("GET", path, null, etag, limit)

    fun post(path: String, body: JsonObject): Answer = send("POST", path, body.bytes(), null, MAX_ANSWER)

    private fun url(path: String): HttpUrl = try {
        HttpUrl.Builder().scheme("https").host(address.removeSurrounding("[", "]")).port(port).encodedPath(path).build()
    } catch (error: IllegalArgumentException) {
        throw ServerException(ServerProblem.UNREACHABLE, "address", error)
    }

    /** A large answer, read by [use] while it arrives. Takes as long as it takes, but never waits long for the next piece. */
    fun <T> open(path: String, etag: String?, range: String?, use: (SentFile) -> T): T {
        val request = Request.Builder().url(url(path))
            .header("Connection", "close")
            .header("Accept-Encoding", "identity")
            .apply { token?.let { header("Authorization", "Bearer $it") } }
            .apply { if (!etag.isNullOrEmpty()) header("If-None-Match", etag) }
            .apply { range?.let { header("Range", it) } }
            .build()
        val patient = client.newBuilder().readTimeout(Duration.ofSeconds(40)).callTimeout(Duration.ZERO).build()
        try {
            patient.newCall(request).execute().use { response ->
                return use(
                    SentFile(
                        response.code, response.header("ETag").orEmpty().take(200), response.header("Content-Range").orEmpty().take(100),
                        response.header("Retry-After")?.toLongOrNull()?.coerceIn(1, 30) ?: 5,
                        response.body.contentLength(), response.body.byteStream(),
                    ),
                )
            }
        } catch (error: IllegalArgumentException) { // an ETag with characters no header may have
            throw ServerException(ServerProblem.BAD_ANSWER, "header", error)
        } catch (error: IOException) {
            throw translate(error)
        } finally {
            client.connectionPool.evictAll()
        }
    }

    private fun send(method: String, path: String, body: ByteArray?, etag: String?, limit: Long): Answer {
        val request = Request.Builder().url(url(path))
            .method(method, body?.toRequestBody(JSON))
            .header("Connection", "close")
            .header("Accept-Encoding", "identity")
            .apply { token?.let { header("Authorization", "Bearer $it") } }
            .apply { etag?.let { header("If-None-Match", it) } }
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val source = response.body.source()
                if (source.request(limit + 1)) throw ServerException(ServerProblem.BAD_ANSWER, "answer too large")
                return Answer(response.code, response.header("ETag")?.takeIf { it.length <= 200 }, source.readByteArray())
            }
        } catch (error: IOException) {
            throw translate(error)
        } finally {
            client.connectionPool.evictAll()
        }
    }

    companion object {
        private val JSON = "application/json".toMediaType()
        private val SPEC = ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
            .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)
            .cipherSuites(*ConnectionSpec.MODERN_TLS.cipherSuites.orEmpty().filter(::isForwardSecret).toTypedArray())
            .build()

        private fun isForwardSecret(suite: CipherSuite) = !suite.javaName.startsWith("TLS_RSA_")

        fun translate(error: IOException): ServerException = when {
            error is ServerException -> error
            generateSequence<Throwable>(error) { it.cause }.take(8).any { it is WrongCertificate } ->
                ServerException(ServerProblem.WRONG_CERTIFICATE, cause = error)
            else -> ServerException(ServerProblem.UNREACHABLE, error.javaClass.simpleName, error)
        }

        /** The certificate shown at [address]. The handshake is broken off, nothing is sent. */
        fun fingerprintAt(address: String, connections: Connections, timeoutMillis: Int = 5_000): String {
            val seen = Recording()
            val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(seen), SecureRandom()) }
            try {
                val to = connections.lookup(address.removeSurrounding("[", "]")).firstOrNull() ?: throw IOException("no address")
                connections.sockets.createSocket().use { plain ->
                    plain.connect(InetSocketAddress(to, PORT), timeoutMillis)
                    plain.soTimeout = timeoutMillis
                    (context.socketFactory.createSocket(plain, address, PORT, true) as SSLSocket).use { it.startHandshake() }
                }
            } catch (error: SSLException) {
                seen.fingerprint?.let { return it }
                throw translate(error)
            } catch (error: IOException) {
                seen.fingerprint?.let { return it }
                throw translate(error)
            } catch (error: IllegalArgumentException) {
                throw ServerException(ServerProblem.UNREACHABLE, "address", error)
            }
            throw ServerException(ServerProblem.UNREACHABLE, "no certificate")
        }
    }
}

private fun fingerprintOf(certificate: X509Certificate) = sha256(certificate.encoded)

private class WrongCertificate : CertificateException("not the paired server")

/** Trusts one certificate and nothing else. */
private class Pinned(private val fingerprint: String) : X509TrustManager {
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        if (chain.isNullOrEmpty() || fingerprintOf(chain[0]) != fingerprint) throw WrongCertificate()
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?): Unit = throw WrongCertificate()
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

/** Trusts nobody, but remembers who was there. */
private class Recording : X509TrustManager {
    var fingerprint: String? = null

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        fingerprint = chain?.firstOrNull()?.let(::fingerprintOf)
        throw WrongCertificate()
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?): Unit = throw WrongCertificate()
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}
