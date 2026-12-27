package io.github.wi_wissen.goldfish.webapp

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.URLUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume

/**
 * Loads a file into "Downloads", where the browser puts its files too. Not Android's DownloadManager: after a
 * redirect it would send the cookies of the website to the next server as well.
 */
class PageDownload(
    private val context: Context,
    private val folder: File = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
    private val cookies: (String) -> String? = { CookieManager.getInstance().getCookie(it) },
) {
    class Done(val name: String, val uri: Uri?)

    /** Throws [IOException]. [named]: how the page itself calls the file. */
    suspend fun load(url: String, userAgent: String?, disposition: String?, type: String?, named: String? = null): Done = withContext(Dispatchers.IO) {
        if (url.startsWith("data:")) {
            val comma = url.indexOf(',')
            if (comma < 0) throw IOException("no data")
            val head = url.substring(5, comma)
            val text = url.substring(comma + 1)
            val bytes = try {
                if (head.endsWith(";base64")) Base64.decode(Uri.decode(text), Base64.DEFAULT) else Uri.decode(text).toByteArray()
            } catch (_: IllegalArgumentException) {
                throw IOException("damaged data")
            }
            return@withContext store(named ?: URLUtil.guessFileName("https://file/", disposition, head.substringBefore(';')), bytes.size.toLong()) { copy(bytes.inputStream(), it) }
        }
        val connection = open(url, userAgent)
        try {
            // The server may say more here than WebView has passed on.
            val name = URLUtil.guessFileName(url, connection.getHeaderField("Content-Disposition") ?: disposition, connection.contentType ?: type)
            store(name, connection.contentLengthLong) { copy(connection.inputStream, it) }
        } finally {
            connection.disconnect()
        }
    }

    /** A file of [size] that [read] gives piece by piece, each from the place it is asked for. Throws [IOException]. */
    suspend fun keep(named: String?, type: String?, size: Long, read: suspend (Long) -> ByteArray): Done = withContext(Dispatchers.IO) {
        store(named ?: URLUtil.guessFileName("https://file/", null, type?.ifEmpty { null }), size) { output ->
            var written = 0L
            while (written < size) {
                val piece = read(written)
                if (piece.isEmpty()) throw IOException("file incomplete")
                output.write(piece)
                written += piece.size
            }
            written
        }
    }

    /** Follows redirects itself, so that every server gets its own cookies only. */
    private fun open(first: String, userAgent: String?): HttpURLConnection {
        var url = URL(first)
        repeat(MAX_HOPS) {
            val connection = url.openConnection() as? HttpURLConnection ?: throw IOException("no web address")
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (userAgent != null) connection.setRequestProperty("User-Agent", userAgent)
            cookies(url.toString())?.let { connection.setRequestProperty("Cookie", it) }
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_OK) return connection
            val next = connection.getHeaderField("Location")
            connection.disconnect()
            if (code !in 300..399 || next == null) throw IOException("HTTP $code")
            val target = URL(url, next)
            if (url.protocol == "https" && target.protocol != "https") throw IOException("https only")
            url = target
        }
        throw IOException("too many redirects")
    }

    private suspend fun store(name: String, announced: Long, write: suspend (OutputStream) -> Long): Done {
        if (announced > MAX_BYTES) throw IOException("file too large")
        folder.mkdirs()
        val part = File.createTempFile(".guppy", ".part", folder)
        try {
            val written = part.outputStream().use { write(it) }
            if (announced >= 0 && written != announced) throw IOException("file incomplete")
            val target = free(name)
            if (!part.renameTo(target)) throw IOException("not stored")
            return Done(target.name, published(target))
        } finally {
            part.delete()
        }
    }

    private suspend fun copy(input: InputStream, output: OutputStream): Long = input.use {
        val buffer = ByteArray(128 * 1024)
        var written = 0L
        var count = input.read(buffer)
        while (count >= 0) {
            coroutineContext.ensureActive()
            written += count
            if (written > MAX_BYTES) throw IOException("file too large")
            output.write(buffer, 0, count)
            count = input.read(buffer)
        }
        written
    }

    /** "Aufgabe (1).pdf" if there is an "Aufgabe.pdf" already. */
    private fun free(wanted: String): File {
        // The name comes from the server: no folder, not hidden, not endless.
        val name = File(wanted).name.trimStart('.').takeLast(MAX_NAME).ifEmpty { "download" }
        val stem = name.substringBeforeLast('.')
        val end = name.removePrefix(stem)
        return generateSequence(0) { it + 1 }.map { File(folder, if (it == 0) name else "$stem ($it)$end") }.first { !it.exists() }
    }

    /** Other apps see the file, and one of them can open it. */
    private suspend fun published(file: File): Uri? = suspendCancellableCoroutine { waiting ->
        MediaScannerConnection.scanFile(context, arrayOf(file.path), null) { _, uri -> if (waiting.isActive) waiting.resume(uri) }
    }

    private companion object {
        const val MAX_HOPS = 10
        const val MAX_NAME = 120
        const val MAX_BYTES = 1024L * 1024 * 1024
    }
}
