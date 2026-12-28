package io.github.wi_wissen.goldfish.apps

import io.github.wi_wissen.goldfish.server.AppCache
import io.github.wi_wissen.goldfish.server.SentFile
import io.github.wi_wissen.goldfish.server.ServerException
import io.github.wi_wissen.goldfish.server.UploadedApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** What the school's own network offers right now. */
class SchoolNetwork(
    /** In the order they are asked. */
    val caches: List<AppCache> = emptyList(),
    /** The APKs of the school itself; null without a server that has any. */
    val uploaded: List<UploadedApp>? = null,
    val load: (UploadedApp, File) -> Unit = { _, _ -> throw IOException("no server") },
) {
    val isEmpty: Boolean get() = caches.isEmpty() && uploaded == null
}

/**
 * The same addresses by way of a cache in the school, so that a room full of tablets loads each app from the internet
 * once. A cache is not trusted: [used] tells the updater that something came from one, and if the result is not good,
 * it asks again with [bypass]. Without a cache, or if none can help, everything is as with [direct].
 */
class SchoolDownloads(
    val direct: Downloads,
    private val look: suspend () -> SchoolNetwork,
    private val patienceMs: Long = 30 * 60_000L,
) : Downloads {
    var network = SchoolNetwork()
        private set

    /** Something came from a cache since [begin]. */
    var used = false
        private set
    private var bypass = false
    private val silent = mutableSetOf<AppCache>()

    /** Once before each search. */
    suspend fun prepare(): SchoolNetwork = look().also {
        network = it
        silent.clear()
    }

    fun begin(bypass: Boolean) {
        this.bypass = bypass
        used = false
    }

    override suspend fun text(url: String): String = cached(url) { sent ->
        val bytes = sent.content.readAtMost(HttpDownloads.MAX_TEXT + 1)
        if (bytes.size > HttpDownloads.MAX_TEXT) throw IOException("answer too large")
        bytes.decodeToString()
    } ?: direct.text(url)

    override suspend fun file(url: String, target: File, etag: String?): String? {
        class Mark(val text: String?)
        val mark = cached(url, etag) { sent ->
            if (sent.status == 304) return@cached Mark(null)
            target.parentFile?.mkdirs()
            HttpDownloads.expectSpace(sent.length, target)
            val written = sent.content.copyAtMost(target)
            if (sent.length >= 0 && sent.length != written) throw IOException("file incomplete")
            Mark(sent.etag)
        }
        return if (mark != null) mark.text else direct.file(url, target, etag)
    }

    override suspend fun range(url: String, from: Long?, count: Int): Downloads.Part? =
        cached(url, range = HttpDownloads.rangeOf(from, count)) { sent ->
            if (sent.status == 206) HttpDownloads.part(sent.contentRange, sent.content, count) else null
        } ?: direct.range(url, from, count)

    /** A cache keeps files, not where a page leads to. */
    override suspend fun redirect(url: String): String? = direct.redirect(url)

    /** Null: no cache could help. */
    private suspend fun <T : Any> cached(url: String, etag: String? = null, range: String? = null, use: (SentFile) -> T?): T? {
        if (bypass) return null
        for (cache in network.caches - silent) {
            val found = try {
                patiently(cache, url, etag, range, use)
            } catch (_: ServerException) {
                silent += cache // one wait is enough: not for every other file again
                null
            }
            if (found != null) {
                used = true
                return found
            }
        }
        return null
    }

    /** While the cache is loading the file itself it says so, and all the others wait like this one. */
    private suspend fun <T : Any> patiently(cache: AppCache, url: String, etag: String?, range: String?, use: (SentFile) -> T?): T? {
        var waited = 0L
        while (true) {
            var again = 0L
            val found = withContext(Dispatchers.IO) {
                cache.get(url, etag, range) { sent ->
                    when (sent.status) {
                        200, 206, 304 -> use(sent)
                        503 -> null.also { again = sent.retrySeconds * 1000 }
                        else -> null
                    }
                }
            }
            if (again == 0L || waited >= patienceMs) return found
            delay(again)
            waited += again
        }
    }
}
