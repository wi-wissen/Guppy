// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

import okhttp3.Credentials.basic
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * A WebDAV server such as Nextcloud or LernSax. Signs in with "Basic", which `dav://` sends readable for
 * everyone in the network: schools should use `davs://`. The password goes to the configured server only,
 * never to where it redirects.
 */
internal class WebDavDrive(address: DriveAddress, credentials: Credentials, client: OkHttpClient) : Drive {
    private val credentials = credentials.copy()
    private val client = client.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /** Ends with a slash. */
    private val base: HttpUrl = HttpUrl.Builder()
        .scheme(if (address.scheme == "davs") "https" else "http")
        .host(address.host)
        .apply { address.port?.let(::port) }
        .apply { address.folders.forEach(::addPathSegment) }
        .addPathSegment("")
        .build()

    @Volatile
    private var closed = false

    private fun url(path: DrivePath, folder: Boolean = false): HttpUrl =
        base.newBuilder().apply {
            path.names.forEachIndexed { index, name ->
                // The base ends with an empty segment, which the first name replaces.
                if (index == 0) setPathSegment(base.pathSize - 1, name) else addPathSegment(name)
            }
            if (folder && !path.isRoot) addPathSegment("")
        }.build()

    /** The answer, whatever its status. The caller closes it. */
    private fun send(method: String, url: HttpUrl, body: RequestBody? = null, headers: Map<String, String> = emptyMap()): Response {
        if (closed) throw DriveException(DriveProblem.CLOSED)
        var target = url
        repeat(MAX_REDIRECTS) {
            val password = credentials.password()
            val request = Request.Builder().url(target).method(method, body)
                .header("Authorization", basic(credentials.user, String(password), Charsets.UTF_8))
                .apply { headers.forEach { (name, value) -> header(name, value) } }
                .build()
            password.fill('\u0000')
            val response = try {
                client.newCall(request).execute()
            } catch (error: IOException) {
                throw translate(error)
            }
            if (response.code !in REDIRECTS) return response
            val next = response.header("Location")?.let(target::resolve)
            response.close()
            // Servers send folders without a slash to the address with one. Other servers get nothing.
            if (next == null || next.scheme != base.scheme || next.host != base.host || next.port != base.port) {
                throw DriveException(DriveProblem.UNREACHABLE, "redirect to another server")
            }
            target = next
        }
        throw DriveException(DriveProblem.UNREACHABLE, "too many redirects")
    }

    private fun Response.checked(exists: DriveProblem = DriveProblem.CHANGED): Response {
        if (isSuccessful) return this
        val problem = when (code) {
            401 -> DriveProblem.SIGN_IN
            403 -> DriveProblem.DENIED
            404, 409, 410 -> DriveProblem.NOT_FOUND
            412 -> exists
            423 -> DriveProblem.BUSY
            413, 507 -> DriveProblem.FULL
            502, 503, 504 -> DriveProblem.UNREACHABLE
            else -> DriveProblem.OTHER
        }
        val status = code
        close()
        throw DriveException(problem, "HTTP $status")
    }

    override fun connect() {
        if (!stat(DrivePath.ROOT).isFolder) throw DriveException(DriveProblem.NOT_FOUND, "no folder")
    }

    private fun properties(url: HttpUrl, depth: Int): List<DavResponse> =
        send("PROPFIND", url, PROPFIND.toRequestBody(XML), mapOf("Depth" to "$depth")).checked().use { response ->
            // Any web server answers something; only this is WebDAV.
            if (response.code != 207) throw DriveException(DriveProblem.NOT_FOUND, "no WebDAV")
            val source = response.body.source()
            try {
                if (source.request(DavXml.MAX_BYTES + 1L)) throw DriveException(DriveProblem.OTHER, "answer too long")
                DavXml.parse(source.readByteArray())
            } catch (error: DriveException) {
                throw error
            } catch (error: IOException) {
                throw translate(error)
            }
        }

    private fun DavResponse.entry(path: DrivePath) = DriveEntry(
        path, isFolder, if (isFolder) 0 else size, modified,
        if (isFolder) null else etag ?: "$size-${modified?.toEpochMilli()}",
    )

    override fun stat(path: DrivePath): DriveEntry =
        properties(url(path), 0).firstOrNull()?.entry(path) ?: throw DriveException(DriveProblem.NOT_FOUND)

    override fun list(folder: DrivePath): List<DriveEntry> {
        val url = url(folder, folder = true)
        val own = url.pathSegments.filter(String::isNotEmpty)
        val entries = LinkedHashMap<String, DriveEntry>()
        var isFolder = false
        for (it in properties(url, 1)) {
            // Only the path counts: behind a proxy the server may write another name or scheme.
            val names = url.resolve(it.href)?.pathSegments?.filter(String::isNotEmpty) ?: continue
            if (names == own) isFolder = isFolder || it.isFolder
            if (names.size != own.size + 1 || names.subList(0, own.size) != own) continue
            val name = names.last()
            if (DrivePath.isName(name)) entries[name] = it.entry(folder.child(name))
        }
        if (!isFolder && entries.isEmpty()) throw DriveException(DriveProblem.NOT_FOUND, "no folder")
        return entries.values.toList()
    }

    override fun open(path: DrivePath): DriveFile {
        val entry = stat(path)
        if (entry.isFolder) throw DriveException(DriveProblem.DENIED, "a folder")
        return OpenFile(entry)
    }

    /** Reads on from where the last read ended; a jump asks the server for the rest from there. */
    private inner class OpenFile(override val entry: DriveEntry) : DriveFile {
        private var response: Response? = null
        private var source: BufferedSource? = null
        private var at = 0L

        override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            if (closed) throw DriveException(DriveProblem.CLOSED)
            if (length == 0 || (entry.size in 0..position)) return 0
            try {
                val gap = position - at
                if (source == null || gap < 0 || gap > SKIP) start(position) else source!!.skip(gap)
                at = position
                val count = source!!.read(buffer, offset, length)
                if (count < 0) {
                    if (entry.size > position) throw DriveException(DriveProblem.UNREACHABLE, "answer cut off")
                    return 0
                }
                at += count
                return count
            } catch (error: IOException) {
                close()
                throw translate(error)
            }
        }

        private fun start(position: Long) {
            close()
            val strong = entry.version?.takeIf { it.startsWith('"') }
            val headers = buildMap {
                put("Accept-Encoding", "identity")
                if (position > 0) put("Range", "bytes=$position-")
                if (strong != null) put("If-Match", strong)
            }
            val answer = send("GET", url(entry.path), headers = headers).let { if (it.code == 416) it.also(Response::close) else it.checked() }
            if (answer.code == 416) throw DriveException(DriveProblem.CHANGED)
            val from = when (answer.code) {
                206 -> RANGE.find(answer.header("Content-Range").orEmpty())?.groupValues?.get(1)?.toLongOrNull()
                else -> 0L // The server knows no ranges: everything from the start.
            }
            response = answer
            source = answer.body.source()
            if (from == null || from > position) throw DriveException(DriveProblem.OTHER, "wrong range")
            source!!.skip(position - from)
        }

        override fun close() {
            response?.close()
            response = null
            source = null
        }
    }

    /**
     * A PUT with a length: what breaks off in between is no file for the server. Conditions keep it from
     * replacing what somebody else has stored meanwhile.
     */
    override fun write(path: DrivePath, source: File, replacing: DriveEntry?): DriveEntry {
        if (path.isRoot) throw DriveException(DriveProblem.BAD_NAME)
        val now = try {
            stat(path)
        } catch (error: DriveException) {
            if (error.problem != DriveProblem.NOT_FOUND) throw error
            null
        }
        if (replacing == null && now != null) throw DriveException(DriveProblem.EXISTS)
        if (replacing != null && now?.version != replacing.version) throw DriveException(DriveProblem.CHANGED)
        val condition = when {
            replacing == null -> mapOf("If-None-Match" to "*")
            replacing.version?.startsWith('"') == true -> mapOf("If-Match" to replacing.version)
            else -> emptyMap()
        }
        send("PUT", url(path), source.asRequestBody(BINARY), condition)
            .checked(if (replacing == null) DriveProblem.EXISTS else DriveProblem.CHANGED).close()
        return stat(path)
    }

    override fun createFolder(path: DrivePath) {
        val response = send("MKCOL", url(path, folder = true))
        if (response.code == 405) {
            response.close()
            throw DriveException(DriveProblem.EXISTS)
        }
        response.checked().close()
    }

    override fun delete(path: DrivePath) {
        if (path.isRoot) throw DriveException(DriveProblem.DENIED)
        finish(send("DELETE", url(path, stat(path).isFolder)).checked())
    }

    override fun move(from: DrivePath, to: DrivePath) {
        if (from.isRoot || to.isRoot) throw DriveException(DriveProblem.DENIED)
        val folder = stat(from).isFolder
        val headers = mapOf("Destination" to url(to, folder).toString(), "Overwrite" to "F")
        finish(send("MOVE", url(from, folder), headers = headers).checked(DriveProblem.EXISTS))
    }

    /** 207 after a change means that some of it failed. */
    private fun finish(response: Response) {
        val partly = response.code == 207
        response.close()
        if (partly) throw DriveException(DriveProblem.DENIED, "not everything")
    }

    override fun close() {
        closed = true
        credentials.close()
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
    }

    private fun translate(error: IOException): DriveException = when {
        error is DriveException -> error
        closed -> DriveException(DriveProblem.CLOSED, cause = error)
        error is SSLException -> DriveException(DriveProblem.INSECURE, error.javaClass.simpleName, error)
        else -> DriveException(DriveProblem.UNREACHABLE, error.javaClass.simpleName, error)
    }

    private companion object {
        const val MAX_REDIRECTS = 5
        const val SKIP = 256 * 1024L
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
        val RANGE = Regex("^bytes ([0-9]+)-")
        val XML = "application/xml; charset=utf-8".toMediaType()
        val BINARY = "application/octet-stream".toMediaType()
        const val PROPFIND = "<?xml version=\"1.0\" encoding=\"utf-8\"?><propfind xmlns=\"DAV:\"><prop>" +
            "<resourcetype/><getcontentlength/><getlastmodified/><getetag/></prop></propfind>"
    }
}
