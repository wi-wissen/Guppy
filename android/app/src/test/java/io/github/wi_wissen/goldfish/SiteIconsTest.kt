package io.github.wi_wissen.goldfish

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.wi_wissen.goldfish.webapp.IconLinks
import io.github.wi_wissen.goldfish.webapp.IconPicture
import io.github.wi_wissen.goldfish.webapp.PageDownload
import io.github.wi_wissen.goldfish.webapp.SiteIcons
import io.github.wi_wissen.goldfish.webapp.StartPage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SiteIconsTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val base get() = "http://127.0.0.1:${server.address.port}"
    private val asked = mutableListOf<String>()

    private fun HttpExchange.answer(code: Int, body: ByteArray = ByteArray(0), vararg headers: Pair<String, String>) {
        headers.forEach { responseHeaders.add(it.first, it.second) }
        sendResponseHeaders(code, if (body.isEmpty()) -1 else body.size.toLong())
        if (body.isNotEmpty()) responseBody.write(body)
        close()
    }

    private fun on(path: String, action: HttpExchange.() -> Unit) {
        server.createContext(path) { exchange ->
            asked += exchange.requestURI.path
            if (exchange.requestURI.path == path) exchange.action() else exchange.answer(404)
        }
    }

    @Before fun start() = server.start()
    @After fun stop() = server.stop(0)

    private fun png(size: Int, color: Int = Color.RED): ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.compress(Bitmap.CompressFormat.PNG, 100, it)
    }.toByteArray()

    @Test
    fun `finds what a page names`() {
        val found = IconLinks.inPage(
            """<html><head><LINK rel="manifest" href='/m.json?a=1&amp;b=2'><link href=touch.png rel=apple-touch-icon>
               <link rel="shortcut icon" href="/s.ico"><link rel="icon" sizes="32x32 512x512" href="//cdn.example.org/l.png">
               <link rel="icon" href="/v.svg"><link rel="icon" href="javascript:alert(1)"><link rel="icon" href="http://plain.example/i.png"></head>""",
            "https://school.example/de/start",
        )
        assertEquals("https://school.example/m.json?a=1&b=2", found.manifest)
        assertEquals(listOf("https://school.example/de/touch.png", "https://cdn.example.org/l.png", "https://school.example/s.ico"), found.icons)
        assertEquals(
            listOf("https://school.example/i/cut.png", "https://school.example/i/512.png", "https://school.example/i/192.png", "https://school.example/i/96.png"),
            IconLinks.inManifest(
                """{"icons": [{"src": "96.png", "sizes": "96x96"}, {"src": "512.png", "sizes": "512x512"}, {"src": "a.svg", "sizes": "any", "type": "image/svg+xml"},
                   {"src": "192.png", "sizes": "192x192"}, {"src": "cut.png", "sizes": "128x128", "purpose": "any maskable"}, 7, {"src": "m.png", "purpose": "monochrome"}, {"sizes": "1x1"}]}""",
                "https://school.example/i/m.json",
            ),
        )
        assertEquals(Color.rgb(0x1b, 0x2b, 0x4b), IconLinks.colorInManifest("""{"theme_color": "#1B2B4B"}"""))
        assertEquals(Color.WHITE, IconLinks.inPage("<meta content='#fff' name=theme-color>", "https://a.example/").color)
        listOf("", "red", "#12", "#12345678", "url(a)", null).forEach { assertNull(it, IconLinks.color(it)) }
        listOf("", "[]", "{", """{"icons": {}}""", """{"icons": [null]}""").forEach { assertEquals(it, emptyList<String>(), IconLinks.inManifest(it, "https://a.example/")) }
    }

    @Test
    fun `pictures have one size, damaged ones are none`() {
        listOf(48, 180, 1000).forEach { assertEquals(IconPicture.SIZE, IconPicture.decode(png(it))!!.width) }
        assertNull("too small", IconPicture.decode(png(16)))
        assertNull(IconPicture.decode("no picture".toByteArray()))
        assertNull(IconPicture.decode(ByteArray(0)))
        val icon = IconPicture.decode(png(300))!!
        assertEquals(Color.RED, icon.getPixel(96, 96))
        assertEquals("a square as it came", Color.RED, icon.getPixel(0, 0))
        assertEquals("round corner", 0, Color.alpha(IconPicture.rounded(icon).getPixel(0, 0)))
        val clear = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val wide = IconPicture.decode(ByteArrayOutputStream().also { clear.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())!!
        assertEquals("stays clear", 0, Color.alpha(wide.getPixel(10, 10)))
        assertEquals("the website's colour to the corner", Color.GREEN, IconPicture.letter("A", "a", Color.GREEN).getPixel(0, 0))
        listOf("", "  ", "ANTON", "\uD83D\uDE00", "\uD835\uDD38").forEach { assertNotNull(IconPicture.letter(it, "a")) }
    }

    @Test
    fun `an icon is fetched once and goes with its website`() = runBlocking {
        on("/start") { answer(200, """<link rel="manifest" href="/m.json">""".toByteArray()) }
        on("/m.json") { answer(200, """{"theme_color": "#102030", "icons": [{"src": "/broken.png", "sizes": "512x512"}, {"src": "/good.png", "sizes": "192x192"}]}""".toByteArray()) }
        on("/good.png") { answer(200, png(192, Color.GREEN)) }
        val icons = SiteIcons(ApplicationProvider.getApplicationContext(), {}, folder.newFolder("icons"), decode = { IconPicture.decode(it) })
        val page = StartPage("$base/start", "Start")
        val without = StartPage("$base/none", "None")
        icons.refresh(listOf(page, without))
        assertEquals(1, icons.version.value)
        assertEquals(Color.GREEN, icons.picture(page).getPixel(96, 96))
        assertEquals(IconPicture.SIZE, icons.picture(without).width)
        asked.clear()
        icons.refresh(listOf(page))
        assertEquals("nothing is asked again", emptyList<String>(), asked)
        icons.refresh(emptyList())
        assertTrue(folder.root.resolve("icons").listFiles()!!.isEmpty())
    }

    @Test
    fun `a download gives every server only its own cookies`() = runBlocking {
        val seen = mutableListOf<String?>()
        on("/file") { seen += requestHeaders.getFirst("Cookie"); answer(302, ByteArray(0), "Location" to "http://localhost:${server.address.port}/real") }
        on("/real") { seen += requestHeaders.getFirst("Cookie"); answer(200, "content".toByteArray(), "Content-Disposition" to "attachment; filename=\"../../a.txt\"", "Content-Type" to "text/plain") }
        on("/loop") { answer(302, ByteArray(0), "Location" to "/loop") }
        val target = folder.newFolder("Download")
        val download = PageDownload(ApplicationProvider.getApplicationContext(), target) { if ("127.0.0.1" in it) "session=1" else null }
        runCatching { kotlinx.coroutines.withTimeoutOrNull(3_000) { download.load("$base/file", "agent", null, null) } }
        assertEquals(listOf("session=1", null), seen)
        assertEquals("inside the folder", listOf("a.txt"), target.list()!!.toList())
        assertEquals("content", target.resolve("a.txt").readText())
        val failed = runCatching { download.load("$base/loop", null, null, null) }.exceptionOrNull()
        assertTrue("$failed", failed is IOException)
        assertEquals(1, target.list()!!.size)
    }

    @Test
    fun `a file a page has made is put together from its pieces, or not kept at all`() = runBlocking {
        val target = folder.newFolder("Download")
        val download = PageDownload(ApplicationProvider.getApplicationContext(), target) { null }
        val content = ByteArray(1_000) { it.toByte() }
        suspend fun keep(name: String?, type: String?, piece: (Int) -> ByteArray) =
            kotlinx.coroutines.withTimeoutOrNull(1_000) { download.keep(name, type, 1_000) { piece(it.toInt()) } }
        keep("../Dreieck.ggb", "") { content.copyOfRange(it, minOf(it + 300, 1_000)) }
        assertEquals(listOf("Dreieck.ggb"), target.list()!!.toList())
        assertTrue(content.contentEquals(target.resolve("Dreieck.ggb").readBytes()))
        val failed = runCatching { keep("half", null) { if (it == 0) content.copyOf(300) else ByteArray(0) } }.exceptionOrNull()
        assertTrue("$failed", failed is IOException)
        val longer = runCatching { keep("longer", null) { ByteArray(700) } }.exceptionOrNull()
        assertTrue("$longer", longer is IOException)
        assertEquals("nothing half is left", 1, target.list()!!.size)
    }
}
