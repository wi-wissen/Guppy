package io.github.wi_wissen.goldfish.apps

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.coroutineContext

/** Not a fault of the network: loading it again does not help. */
class NoSpaceException : Exception("not enough space")

/** What the updater needs from the web, replaceable in tests. */
interface Downloads {
    /** A small text file. Throws [IOException]. */
    suspend fun text(url: String): String

    /**
     * Loads [url] into [target]. [etag] is the mark of the version already installed; null as
     * result means that nothing changed. Otherwise the new mark, empty if the server sends none.
     */
    suspend fun file(url: String, target: File, etag: String?): String?

    /** The last [count] bytes with their start position, or null if the server cannot do that. */
    suspend fun range(url: String, from: Long?, count: Int): Part?

    /** Where [url] leads to, without going there and always from the publisher himself. Null if it leads nowhere else. */
    suspend fun redirect(url: String): String?

    class Part(val start: Long, val total: Long, val bytes: ByteArray)
}

/** [tlsOnly] is false in the tests of this class alone. */
class HttpDownloads(
    private val connectMs: Int = 15_000,
    private val readMs: Int = 30_000,
    private val tlsOnly: Boolean = true,
    private val free: (File) -> Long = File::getUsableSpace,
) : Downloads {
    override suspend fun text(url: String): String = withContext(Dispatchers.IO) {
        open(url) { connection ->
            connection.expect(HttpURLConnection.HTTP_OK)
            val bytes = connection.inputStream.use { it.readAtMost(MAX_TEXT + 1) }
            if (bytes.size > MAX_TEXT) throw IOException("answer too large")
            bytes.decodeToString()
        }
    }

    override suspend fun file(url: String, target: File, etag: String?): String? = withContext(Dispatchers.IO) {
        open(url, { if (!etag.isNullOrEmpty()) setRequestProperty("If-None-Match", etag) }) { connection ->
            if (connection.responseCode == HttpURLConnection.HTTP_NOT_MODIFIED) return@open null
            connection.expect(HttpURLConnection.HTTP_OK)
            val announced = connection.contentLengthLong
            if (announced > MAX_FILE) throw IOException("file too large")
            target.parentFile?.mkdirs()
            expectSpace(announced, target, free)
            val context = coroutineContext
            val written = connection.inputStream.use { it.copyAtMost(target) { context.ensureActive() } }
            if (announced >= 0 && written != announced) throw IOException("file incomplete")
            connection.getHeaderField("ETag").orEmpty()
        }
    }

    override suspend fun range(url: String, from: Long?, count: Int): Downloads.Part? = withContext(Dispatchers.IO) {
        open(url, { setRequestProperty("Range", rangeOf(from, count)) }) { connection ->
            if (connection.responseCode != HttpURLConnection.HTTP_PARTIAL) return@open null
            connection.inputStream.use { part(connection.getHeaderField("Content-Range").orEmpty(), it, count) }
        }
    }

    override suspend fun redirect(url: String): String? = withContext(Dispatchers.IO) {
        open(url, {
            requestMethod = "HEAD"
            instanceFollowRedirects = false
        }) { connection ->
            when (connection.responseCode) {
                HttpURLConnection.HTTP_OK -> null
                in REDIRECTS -> connection.getHeaderField("Location")?.let {
                    try {
                        URL(connection.url, it).toString()
                    } catch (_: MalformedURLException) {
                        null
                    }
                }
                else -> throw HttpStatusException(connection.responseCode)
            }
        }
    }

    private inline fun <T> open(
        url: String,
        prepare: HttpURLConnection.() -> Unit = {},
        use: (HttpURLConnection) -> T,
    ): T {
        // Follows redirects, but never from https to http.
        // Cleartext is allowed in the manifest for the drives of a school that has nothing better, and only there.
        val connection = URL(url).openConnection() as HttpURLConnection
        if (tlsOnly && connection !is HttpsURLConnection) throw IOException("https only")
        connection.connectTimeout = connectMs
        connection.readTimeout = readMs
        connection.setRequestProperty("User-Agent", "Guppy")
        connection.setRequestProperty("Accept-Encoding", "identity")
        connection.prepare()
        try {
            return use(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun HttpURLConnection.expect(code: Int) {
        if (responseCode != code) throw HttpStatusException(responseCode)
    }

    internal companion object {
        const val MAX_TEXT = 4 * 1024 * 1024
        const val MAX_FILE = 1024L * 1024 * 1024

        /** Left for Android and the person at the tablet, who also saves something. */
        private const val SPARE = 256L * 1024 * 1024

        /** An app lies there twice while it is being installed. Loading 800 MB to find that out at the end helps nobody. */
        fun expectSpace(announced: Long, target: File, free: (File) -> Long = File::getUsableSpace) {
            if (announced > 0 && free(target.absoluteFile.parentFile!!) < 2 * announced + SPARE) throw NoSpaceException()
        }

        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private val CONTENT_RANGE = Regex("bytes (\\d{1,18})-\\d+/(\\d{1,18})")

        fun rangeOf(from: Long?, count: Int): String = if (from == null) "bytes=-$count" else "bytes=$from-${from + count - 1}"

        fun part(contentRange: String, content: InputStream, count: Int): Downloads.Part? {
            val match = CONTENT_RANGE.matchEntire(contentRange) ?: return null
            return Downloads.Part(match.groupValues[1].toLong(), match.groupValues[2].toLong(), content.readAtMost(count))
        }
    }
}

/** Returns the number of bytes. [goOn] throws to stop. */
internal inline fun InputStream.copyAtMost(target: File, limit: Long = HttpDownloads.MAX_FILE, goOn: () -> Unit = {}): Long {
    var written = 0L
    target.outputStream().use { output ->
        val buffer = ByteArray(128 * 1024)
        while (true) {
            goOn()
            val count = read(buffer)
            if (count < 0) return written
            written += count
            if (written > limit) throw IOException("file too large")
            output.write(buffer, 0, count)
        }
    }
}

/** `readNBytes` exists from Android 13 on only. */
internal fun InputStream.readAtMost(count: Int): ByteArray {
    val result = ByteArrayOutputStream()
    val buffer = ByteArray(32 * 1024)
    while (result.size() < count) {
        val read = read(buffer, 0, minOf(buffer.size, count - result.size()))
        if (read < 0) break
        result.write(buffer, 0, read)
    }
    return result.toByteArray()
}

class HttpStatusException(val status: Int) : IOException("HTTP $status")
