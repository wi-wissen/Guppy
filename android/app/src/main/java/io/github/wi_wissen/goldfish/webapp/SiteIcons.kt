package io.github.wi_wissen.goldfish.webapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import io.github.wi_wissen.goldfish.apps.NetworkGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * The icons of the websites, fetched once and kept. They belong to the setup of the tablet like the icon of an app,
 * so a reset leaves them. Without one the start screen shows a letter.
 */
class SiteIcons(
    private val context: Context,
    private val network: NetworkGate,
    private val folder: File = folder(context),
    private val fetch: (String, Int) -> Answer = ::load,
    private val decode: suspend (ByteArray) -> Bitmap? = { IconDecoder.decode(context, it) },
) {
    /** [url]: where the redirects ended. */
    class Answer(val url: String, val bytes: ByteArray)

    private val changes = MutableStateFlow(0)

    /** Another number: an icon has arrived. */
    val version: StateFlow<Int> = changes.asStateFlow()
    private val running = Mutex()

    fun bitmap(page: StartPage): Bitmap = read(folder, page.key) ?: IconPicture.letter(page.name, page.key)

    /** Fetches what is missing and forgets the icons of websites that are gone. */
    suspend fun refresh(pages: List<StartPage>) = running.withLock {
        withContext(Dispatchers.IO) {
            val wanted = pages.filter { SiteRules.hostOf(it.url) != null }.associateBy { file(folder, it.key) }
            folder.listFiles().orEmpty().filter { it !in wanted }.forEach(File::delete)
            val missing = wanted.filterKeys { !it.isFile }
            if (missing.isEmpty()) return@withContext
            network.await()
            for ((file, page) in missing) {
                val icon = try {
                    find(page.url)
                } catch (e: IOException) {
                    Log.i("Guppy", "no icon of a website: ${e.javaClass.simpleName}") // tried again after the next start
                    null
                } ?: continue
                folder.mkdirs()
                val part = File(folder, "part")
                part.outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
                if (part.renameTo(file)) changes.value++
            }
        }
    }

    /** The tablet is no longer managed. */
    fun clear() {
        folder.deleteRecursively()
    }

    private suspend fun find(url: String): Bitmap? {
        val page = fetch(url, MAX_PAGE)
        val found = IconLinks.inPage(page.bytes.decodeToString(), page.url)
        val inManifest = found.manifest?.let { address ->
            runCatching { fetch(address, MAX_PAGE) }.getOrNull()?.let { IconLinks.inManifest(it.bytes.decodeToString(), it.url) }
        }.orEmpty()
        val usual = listOf("/apple-touch-icon.png", "/favicon.ico").map { URL(URL(page.url), it).toString() }
        // The manifest's icons are made for this; its first is the best one.
        for (address in (inManifest.take(2) + found.icons.take(3) + usual).distinct()) {
            val bytes = try {
                fetch(address, IconDecoder.MAX_BYTES).bytes
            } catch (_: IOException) {
                continue
            }
            decode(bytes)?.let { return it }
        }
        return null
    }

    companion object {
        /** Icons and manifests are named in the head of a page. */
        private const val MAX_PAGE = 1024 * 1024

        private fun folder(context: Context) = File(context.filesDir, "site-icons")
        private fun file(folder: File, key: String) = File(folder, WebAppWindows.id(key) + ".png")
        private fun read(folder: File, key: String): Bitmap? = file(folder, key).takeIf(File::isFile)?.let { BitmapFactory.decodeFile(it.path) }

        /** For the window itself, which lives in another process. */
        fun read(context: Context, name: String, key: String): Bitmap = read(folder(context), key) ?: IconPicture.letter(name, key)

        /** The first [max] bytes. A picture that was cut off is no picture for the decoder. */
        private fun load(url: String, max: Int): Answer {
            val connection = URL(url).openConnection() as? HttpURLConnection ?: throw IOException("no web address")
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${connection.responseCode}")
                val result = ByteArrayOutputStream()
                connection.inputStream.use { input ->
                    val buffer = ByteArray(32 * 1024)
                    var count = input.read(buffer)
                    while (count >= 0 && result.size() < max) {
                        result.write(buffer, 0, minOf(count, max - result.size()))
                        count = input.read(buffer)
                    }
                }
                return Answer(connection.url.toString(), result.toByteArray())
            } finally {
                connection.disconnect()
            }
        }
    }
}
