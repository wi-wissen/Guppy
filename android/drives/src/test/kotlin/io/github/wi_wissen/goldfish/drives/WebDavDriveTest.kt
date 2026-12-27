// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ServerSocket
import java.net.Socket
import java.time.Instant
import kotlin.concurrent.thread

/** What servers do that Apache does not. */
class WebDavDriveTest {
    private val server = MockWebServer()
    private val other = MockWebServer()

    @Before
    fun start() {
        server.start()
        other.start()
    }

    @After
    fun stop() {
        server.close()
        other.close()
    }

    private fun open(path: String = "dav/mia/"): Drive =
        Credentials("mia", "", "secret".toCharArray()).use {
            WebDavDrive(DriveAddress.of("dav://127.0.0.1:${server.port}/$path", "mia"), it, OkHttpClient())
        }

    private fun multistatus(vararg responses: String) = MockResponse(
        code = 207, body = "<?xml version=\"1.0\"?>\n<d:multistatus xmlns:d=\"DAV:\" xmlns:oc=\"http://owncloud.org/ns\">${responses.joinToString("")}</d:multistatus>",
    )

    private fun folder(href: String) =
        "<d:response><d:href>$href</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop>" +
            "<d:status>HTTP/1.1 200 OK</d:status></d:propstat><d:propstat><d:prop><d:getcontentlength/></d:prop>" +
            "<d:status>HTTP/1.1 404 Not Found</d:status></d:propstat></d:response>"

    private fun file(href: String, size: Int = 10, tag: String = "&quot;abc&quot;") =
        "<d:response><d:href>$href</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>$size</d:getcontentlength>" +
            "<d:getetag>$tag</d:getetag><oc:size>99</oc:size><d:getlastmodified>Sat, 26 Dec 2026 10:00:00 GMT</d:getlastmodified></d:prop>" +
            "<d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"

    @Test
    fun readsTheListOfNextcloud() {
        server.enqueue(
            multistatus(
                folder("/dav/mia/Klasse%207a/"), file("/dav/mia/Klasse%207a/%C3%9Cbung%20%231.txt"),
                folder("https://cloud.example.org/dav/mia/Klasse%207a/Bilder/"),
                // Not in this folder, or no name at all:
                file("/dav/mia/other.txt"), file("/dav/mia/Klasse%207a/a/b.txt"), file("/dav/mia/Klasse%207a/a%2Fb"),
                file("/dav/mia/Klasse%207a/%2e%2e"), file("/etc/passwd"),
            ),
        )
        val folder = DrivePath.ROOT.child("Klasse 7a")
        val entries = open().list(folder)
        assertEquals(
            listOf(
                DriveEntry(folder.child("Übung #1.txt"), false, 10, Instant.parse("2026-12-26T10:00:00Z"), "\"abc\""),
                DriveEntry(folder.child("Bilder"), true, 0, null, null),
            ),
            entries,
        )
        val request = server.takeRequest()
        assertEquals("PROPFIND /dav/mia/Klasse%207a/ HTTP/1.1", request.requestLine)
        assertEquals("1", request.headers["Depth"])
        assertEquals("Basic bWlhOnNlY3JldA==", request.headers["Authorization"])
    }

    @Test
    fun followsARedirectOnTheSameServerOnly() {
        server.enqueue(MockResponse(code = 301, headers = okhttp3.Headers.headersOf("Location", "/dav/mia/x/")))
        server.enqueue(multistatus(folder("/dav/mia/x/")))
        assertTrue(open().stat(DrivePath.ROOT.child("x")).isFolder)
        assertEquals("PROPFIND", server.takeRequest().method)
        assertEquals("PROPFIND /dav/mia/x/ HTTP/1.1", server.takeRequest().requestLine)

        server.enqueue(MockResponse(code = 302, headers = okhttp3.Headers.headersOf("Location", other.url("/dav/").toString())))
        assertEquals(DriveProblem.UNREACHABLE, problem { open().connect() })
        assertEquals("the other server was never asked", 0, other.requestCount)

        repeat(10) { server.enqueue(MockResponse(code = 302, headers = okhttp3.Headers.headersOf("Location", "/dav/mia/"))) }
        assertEquals(DriveProblem.UNREACHABLE, problem { open().connect() })
    }

    @Test
    fun namesTheProblem() {
        val problems = mapOf(
            401 to DriveProblem.SIGN_IN, 403 to DriveProblem.DENIED, 404 to DriveProblem.NOT_FOUND, 423 to DriveProblem.BUSY,
            507 to DriveProblem.FULL, 503 to DriveProblem.UNREACHABLE, 500 to DriveProblem.OTHER, 200 to DriveProblem.NOT_FOUND,
        )
        for ((code, expected) in problems) {
            server.enqueue(MockResponse(code = code, body = "secret"))
            val before = server.requestCount
            assertEquals("$code", expected, problem { open().connect() })
            assertEquals("a refused password is not sent again", before + 1, server.requestCount)
        }
    }

    @Test
    fun refusesHostileAnswers() {
        val bombs = listOf(
            "<!DOCTYPE a [<!ENTITY x \"y\">]><a>&x;</a>", "<!DOCTYPE a SYSTEM \"file:///etc/passwd\"><a/>", "no xml", "",
            "<a>".repeat(1000), "<a>" + "x".repeat(20_000) + "</a>", "\u0000", "<a>&x;</a>",
        )
        for (body in bombs) {
            server.enqueue(MockResponse(code = 207, body = body))
            assertEquals(body.take(20), DriveProblem.OTHER, problem { open().list(DrivePath.ROOT) })
        }
        server.enqueue(multistatus(file("/dav/mia/a", tag = "&quot;a&quot;\n X: y")))
        assertEquals("no line break gets into a header", "10-1798279200000", open().stat(DrivePath.ROOT.child("a")).version)
    }

    @Test
    fun readsWithoutRanges() {
        val bytes = "0123456789"
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                if (request.method == "PROPFIND") multistatus(file("/dav/mia/a")) else MockResponse(body = bytes)
        }
        open().open(DrivePath.ROOT.child("a")).use { file ->
            val buffer = ByteArray(4)
            assertEquals(4, file.read(6, buffer, 0, 4))
            assertEquals("6789", buffer.decodeToString())
            assertEquals(2, file.read(1, buffer, 0, 2))
            assertEquals("12", buffer.decodeToString(0, 2))
        }
    }

    @Test
    fun noticesAFileThatChangedOrEndedEarly() {
        server.enqueue(multistatus(file("/dav/mia/a")))
        server.enqueue(MockResponse(code = 412))
        val changed = open().open(DrivePath.ROOT.child("a"))
        assertEquals(DriveProblem.CHANGED, problem { changed.read(0, ByteArray(10), 0, 10) })
        server.takeRequest()
        assertEquals("\"abc\"", server.takeRequest().headers["If-Match"])

        server.enqueue(multistatus(file("/dav/mia/a")))
        server.enqueue(MockResponse(body = "0123"))
        val short = open().open(DrivePath.ROOT.child("a"))
        assertEquals(DriveProblem.UNREACHABLE, problem { content(short) })
    }

    @Test
    fun storesOnlyUnderItsCondition() {
        val source = java.io.File.createTempFile("guppy", null).apply { writeText("new"); deleteOnExit() }
        val path = DrivePath.ROOT.child("a")
        server.enqueue(MockResponse(code = 404))
        server.enqueue(MockResponse(code = 412)) // Somebody was faster.
        assertEquals(DriveProblem.EXISTS, problem { open().write(path, source, null) })
        server.takeRequest()
        val put = server.takeRequest()
        assertEquals("PUT" to "*", put.method to put.headers["If-None-Match"])
        assertEquals("3", put.headers["Content-Length"])

        repeat(2) { server.enqueue(multistatus(file("/dav/mia/a"))) }
        server.enqueue(MockResponse(code = 412))
        val drive = open()
        val old = drive.stat(path)
        assertEquals(DriveProblem.CHANGED, problem { drive.write(path, source, old) })
        repeat(2) { server.takeRequest() }
        val second = server.takeRequest()
        assertEquals("\"abc\"", second.headers["If-Match"])
        assertNull(second.headers["If-None-Match"])
    }

    @Test
    fun aConnectionThatBreaksIsUnreachable() {
        server.enqueue(MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build())
        assertEquals(DriveProblem.UNREACHABLE, problem { open().connect() })
        assertNotNull(server.takeRequest())
    }

    /** A davs:// address never falls back to an open connection, and an unknown certificate is no small matter. */
    @Test
    fun davsNeedsATrustedServer() {
        ServerSocket(0).use { socket ->
            var first: Int? = null
            val answer = thread {
                socket.accept().use { it: Socket ->
                    first = it.getInputStream().read()
                    it.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n".toByteArray())
                }
            }
            val drive = Credentials("mia", "", "secret".toCharArray()).use {
                WebDavDrive(DriveAddress.of("davs://127.0.0.1:${socket.localPort}/", "mia"), it, OkHttpClient())
            }
            assertEquals(DriveProblem.INSECURE, problem { drive.connect() })
            answer.join(5000)
            assertEquals("the first byte is a TLS handshake", 0x16, first)
        }
    }
}
