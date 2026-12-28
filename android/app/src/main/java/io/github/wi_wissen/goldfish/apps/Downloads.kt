package io.github.wi_wissen.goldfish.apps

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.coroutineContext

/** What the updater needs from the web, replaceable in tests. */
interface Downloads {
    /** A small text file. Throws [IOException]. */
    suspend fun text(url: String): String

    /**
     * Loads [url] into [target]. Throws [NoSpaceException] before it loads what would not fit.
     * [etag] is the mark of the version already installed; null as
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
    /** From this size on a file that broke off is not loaded again from the beginning, also after a restart. */
    private val resumeFrom: Long = 32L * 1024 * 1024,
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
        Remains(target).let { remains -> remains.of(url)?.let { mark -> goOn(url, target, remains, mark)?.let { return@withContext it } } }
        open(url, { if (!etag.isNullOrEmpty()) setRequestProperty("If-None-Match", etag) }) { connection ->
            if (connection.responseCode == HttpURLConnection.HTTP_NOT_MODIFIED) return@open null
            connection.expect(HttpURLConnection.HTTP_OK)
            val announced = connection.contentLengthLong
            if (announced > MAX_FILE) throw IOException("file too large")
            target.parentFile?.mkdirs()
            target.requireSpace(announced)
            val context = coroutineContext
            val mark = connection.getHeaderField("ETag").orEmpty()
            // A weak mark does not promise the same bytes.
            if (announced >= resumeFrom && mark.startsWith('"')) {
                val remains = Remains(target).apply { begin(url, mark) }
                connection.inputStream.use { it.copyAtMost(remains.part) { context.ensureActive() } }
                remains.finish(announced)
            } else {
                val written = connection.inputStream.use { it.copyAtMost(target) { context.ensureActive() } }
                if (announced >= 0 && written != announced) throw IOException("file incomplete")
            }
            mark
        }
    }

    /** Loads what is missing. Null: the file is another one by now, or the server cannot do that. */
    private suspend fun goOn(url: String, target: File, remains: Remains, mark: String): String? {
        val there = remains.part.length()
        val context = coroutineContext
        // The mark of the answer decides, because not every server knows "If-Range".
        return open(url, { setRequestProperty("Range", "bytes=$there-"); setRequestProperty("If-Range", mark) }) { connection ->
            val range = CONTENT_RANGE.matchEntire(connection.getHeaderField("Content-Range").orEmpty())
            val total = range?.groupValues?.get(2)?.toLong() ?: 0
            if (connection.responseCode != HttpURLConnection.HTTP_PARTIAL || connection.getHeaderField("ETag") != mark ||
                range?.groupValues?.get(1)?.toLong() != there || total > MAX_FILE
            ) {
                if (connection.responseCode >= 500 || connection.responseCode == 429) throw HttpStatusException(connection.responseCode) // later
                remains.forget()
                return@open null
            }
            target.requireSpace(total, there)
            connection.inputStream.use { it.copyAtMost(remains.part, append = true) { context.ensureActive() } }
            remains.finish(total)
            mark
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
internal inline fun InputStream.copyAtMost(target: File, limit: Long = HttpDownloads.MAX_FILE, append: Boolean = false, goOn: () -> Unit = {}): Long {
    var written = if (append) target.length() else 0L
    FileOutputStream(target, append).use { output ->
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

/** The beginning of [target] that has arrived so far, and whose it is. */
private class Remains(private val target: File) {
    val part = File(target.path + PART)
    private val note = File(target.path + NOTE)

    /** The mark of the file at [url] if a part of it is here. The address may hold a secret, so only its hash is kept. */
    fun of(url: String): String? {
        val lines = if (part.length() > 0 && note.isFile) note.readLines() else return null
        return lines.getOrNull(1)?.takeIf { lines[0] == AndroidPackages.sha256(url.toByteArray()) }
    }

    fun begin(url: String, mark: String) {
        part.delete()
        note.writeText(AndroidPackages.sha256(url.toByteArray()) + "\n" + mark)
    }

    fun finish(size: Long) {
        if (part.length() < size) throw IOException("file incomplete") // stays for the next time
        if (part.length() > size || !part.renameTo(target)) {
            forget()
            throw IOException("file damaged")
        }
        note.delete()
    }

    fun forget() {
        part.delete()
        note.delete()
    }

    companion object {
        const val PART = ".part"
        const val NOTE = ".note"
    }
}

/** Beginnings of files nobody has gone on with for [ageMs]. */
internal fun File.forgetOldRemains(ageMs: Long) {
    val old = System.currentTimeMillis() - ageMs
    listFiles { file -> (file.name.endsWith(Remains.PART) || file.name.endsWith(Remains.NOTE)) && file.lastModified() < old }?.forEach(File::delete)
}

/** The file itself and the app that Android makes of it, both at the same time. [there]: so much of it is here already. */
internal fun File.requireSpace(size: Long, there: Long = 0) {
    if (size > 0 && (parentFile ?: this).usableSpace < size * 2 - there + SPARE_BYTES) throw NoSpaceException()
}

/** Android needs some room of its own, for example to prepare an app. */
private const val SPARE_BYTES = 200L * 1024 * 1024

class NoSpaceException : IOException("no space")

class HttpStatusException(val status: Int) : IOException("HTTP $status")
