package io.github.wi_wissen.goldfish

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.wi_wissen.goldfish.apps.ApkContents
import io.github.wi_wissen.goldfish.apps.AppResult
import io.github.wi_wissen.goldfish.apps.AppUpdater
import io.github.wi_wissen.goldfish.apps.Downloads
import io.github.wi_wissen.goldfish.apps.FDroid
import io.github.wi_wissen.goldfish.apps.HttpDownloads
import io.github.wi_wissen.goldfish.apps.HttpStatusException
import io.github.wi_wissen.goldfish.apps.InstallException
import io.github.wi_wissen.goldfish.apps.PackageFacts
import io.github.wi_wissen.goldfish.apps.Packages
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.store.ConfigStore
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class UpdaterTest {
    @get:Rule val folder = TemporaryFolder()

    /** The "APK" is a line: package, version, signer, processors. */
    private class FakePackages : Packages {
        val present = mutableMapOf<String, PackageFacts>()
        val installs = mutableListOf<String>()
        var refuse = false
        override fun installed(packageName: String) = present[packageName]
        override fun inspect(apk: File): PackageFacts? {
            val parts = apk.readText().split(' ')
            return if (parts.size >= 3) PackageFacts(parts[0], parts[1].toLong(), parts[1], setOf(parts[2]), parts.drop(3).toSet()) else null
        }
        override suspend fun install(apk: File, facts: PackageFacts) {
            if (refuse) throw InstallException(1)
            installs += "${facts.packageName} ${facts.versionCode}"
            present[facts.packageName] = facts
        }
    }

    private class FakeDownloads(val files: MutableMap<String, String> = mutableMapOf()) : Downloads {
        val loaded = mutableListOf<String>()
        override suspend fun text(url: String) = files[url] ?: throw HttpStatusException(404)
        override suspend fun file(url: String, target: File, etag: String?): String? {
            val content = files[url] ?: throw HttpStatusException(404)
            if (etag == "mark $content") return null
            loaded += url
            target.parentFile!!.mkdirs()
            target.writeText(content)
            return "mark $content"
        }
        override suspend fun range(url: String, from: Long?, count: Int): Downloads.Part? = null
    }

    private val packages = FakePackages()
    private val web = FakeDownloads()
    private val url = "https://example.org/app.apk"

    private fun updater(android: String): AppUpdater {
        val config = ConfigStore(folder.root.resolve("config"), testBox())
        config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.ANDROID to """{"version": 1, "apps": [$android]}""")
        return AppUpdater(
            packages, web, {}, folder.root.resolve("apk"), config::settings, "own", 5, "https://example.org/guppy",
            FDroid(web, listOf("arm64-v8a")), Random(1), onInstalled = { told++ }, abis = listOf("arm64-v8a"),
        )
    }

    private var told = 0
    private val listed = """{"package": "org.example.app", "source": "$url", "signer": "$SIGNER"}"""
    private fun AppUpdater.result(name: String = "org.example.app") = status.value.results[name]

    @Test
    fun `installs, then loads nothing until the file changes`() = runTest {
        val updater = updater(listed)
        web.files[url] = "org.example.app 1 $SIGNER"
        updater.run()
        assertEquals(AppResult.UPDATED, updater.result())
        updater.run()
        assertEquals(AppResult.CURRENT, updater.result())
        assertEquals(1, web.loaded.size)
        web.files[url] = "org.example.app 2 $SIGNER"
        updater.run()
        assertEquals(listOf("org.example.app 1", "org.example.app 2"), packages.installs)
        assertFalse(updater.status.value.running)
        assertTrue("no APK left", folder.root.resolve("apk").listFiles()!!.none { it.name.endsWith(".apk") })
    }

    @Test
    fun `a file for other processors is refused, and loaded again only when it changes`() = runTest {
        val updater = updater(listed)
        web.files[url] = "org.example.app 1 $SIGNER armeabi-v7a x86"
        repeat(2) {
            updater.run()
            assertEquals(AppResult.WRONG_PROCESSOR, updater.result())
        }
        assertEquals(listOf(1, 0, 0), listOf(web.loaded.size, packages.installs.size, told))
        web.files[url] = "org.example.app 1 $SIGNER armeabi-v7a arm64-v8a"
        updater.run()
        assertEquals(AppResult.UPDATED, updater.result())
        assertEquals("the rest of the app hears of it", 1, told)
    }

    @Test
    fun `refuses what does not belong`() = runTest {
        val updater = updater(listed)
        fun check(content: String, expected: AppResult) = runBlocking {
            web.files[url] = content
            updater.run()
            assertEquals(content, expected, updater.result())
        }
        check("org.example.app 1 ${"cd".repeat(32)}", AppResult.WRONG_SIGNER)
        check("org.example.other 1 $SIGNER", AppResult.WRONG_PACKAGE)
        check("rubbish", AppResult.DAMAGED)
        assertTrue(packages.installs.isEmpty())
        packages.present["org.example.app"] = PackageFacts("org.example.app", 9, "9", setOf(SIGNER))
        check("org.example.app 8 $SIGNER", AppResult.OLDER)
        packages.present["org.example.app"] = PackageFacts("org.example.app", 1, "1", setOf("ee".repeat(32)))
        check("org.example.app 8 $SIGNER", AppResult.WRONG_SIGNER)
        assertTrue(packages.installs.isEmpty())
        packages.present.clear()
        packages.refuse = true
        check("org.example.app 8 $SIGNER", AppResult.REFUSED)
        web.files.clear()
        updater.run()
        assertEquals(AppResult.NOT_FOUND, updater.result())
    }

    @Test
    fun `one app that fails does not stop the next`() = runTest {
        val updater = updater("""{"package": "org.example.missing", "source": "fdroid"}, $listed""")
        web.files[url] = "org.example.app 1 $SIGNER"
        updater.run()
        assertEquals(AppResult.NOT_FOUND, updater.result("org.example.missing"))
        assertEquals(AppResult.UPDATED, updater.result())
    }

    @Test
    fun `updates itself last and only with the right hash`() = runTest {
        val updater = updater(listed)
        web.files[url] = "org.example.app 1 $SIGNER"
        val own = "own 6 $SIGNER"
        web.files["https://example.org/guppy/6.apk"] = own
        packages.present["own"] = PackageFacts("own", 5, "5", setOf(SIGNER))
        fun offer(version: Int, hash: String) {
            web.files["https://example.org/guppy/stable.json"] =
                """{"version_code": $version, "url": "https://example.org/guppy/6.apk", "sha256": "$hash"}"""
        }
        updater.run()
        assertEquals("nothing released yet", AppResult.CURRENT, updater.result("own"))
        offer(6, "00".repeat(32))
        updater.run()
        assertEquals(AppResult.DAMAGED, updater.result("own"))
        offer(5, "00".repeat(32))
        updater.run()
        assertEquals(AppResult.CURRENT, updater.result("own"))
        offer(6, io.github.wi_wissen.goldfish.apps.AndroidPackages.sha256(own.toByteArray()))
        updater.run()
        assertEquals("own 6", packages.installs.last())
    }

    @Test
    fun `finds the build for this processor on f-droid`() = runTest {
        val listing = """{"packageName": "org.a", "suggestedVersionCode": 23, "packages": [
            {"versionName": "2", "versionCode": 23}, {"versionName": "2", "versionCode": 22},
            {"versionName": "2", "versionCode": 21}, {"versionName": "1", "versionCode": 13}]}"""
        assertEquals(listOf(23L, 22L, 21L), FDroid.parse(listing))
        assertEquals(
            "suggestion not published", listOf(13L),
            FDroid.parse("""{"suggestedVersionCode": 20, "packages": [{"versionName": "1", "versionCode": 13}, {"versionName": "3", "versionCode": 30}]}"""),
        )
        val apks = mapOf("23" to "x86_64", "22" to "arm64-v8a", "21" to "armeabi-v7a").mapValues { apk("lib/${it.value}/a.so") }
        val downloads = object : Downloads {
            override suspend fun text(url: String) = listing
            override suspend fun file(url: String, target: File, etag: String?) = error("not needed")
            override suspend fun range(url: String, from: Long?, count: Int): Downloads.Part {
                val bytes = apks.getValue(url.substringAfterLast('_').removeSuffix(".apk"))
                val start = from?.toInt() ?: maxOf(0, bytes.size - count)
                return Downloads.Part(start.toLong(), bytes.size.toLong(), bytes.copyOfRange(start, minOf(bytes.size, start + count)))
            }
        }
        val fdroid = FDroid(downloads, listOf("arm64-v8a", "armeabi-v7a"))
        assertEquals(FDroid.Found(22, "https://f-droid.org/repo/org.a_22.apk"), fdroid.find("org.a", null))
        assertEquals(22L, fdroid.find("org.a", 13)?.versionCode)
        assertNull("this build is installed already", fdroid.find("org.a", 22))
    }

    private fun apk(vararg names: String): ByteArray = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { zip ->
            // Large and incompressible, so that the table of contents lies outside of a small tail.
            zip.putNextEntry(ZipEntry("classes.dex"))
            zip.write(Random(3).nextBytes(200_000))
            names.forEach { zip.putNextEntry(ZipEntry(it)) }
            repeat(1500) { zip.putNextEntry(ZipEntry("assets/a-rather-long-name-to-fill-the-table-$it")) }
        }
    }.toByteArray()

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

    @After
    fun stop() = server.stop(0)

    @Test
    fun `http, with ranges, marks and redirects`() = runTest {
        val content = apk("lib/arm64-v8a/a.so", "lib/x86/a.so")
        fun HttpExchange.answer(code: Int, bytes: ByteArray = ByteArray(0)) {
            sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) responseBody.write(bytes)
            close()
        }
        server.createContext("/app.apk") { request ->
            val range = request.requestHeaders.getFirst("Range")
            request.responseHeaders.add("ETag", "\"v1\"")
            when {
                request.requestHeaders.getFirst("If-None-Match") == "\"v1\"" -> request.answer(304)
                range != null -> {
                    val (first, last) = range.removePrefix("bytes=").split('-')
                    val from = if (first.isEmpty()) maxOf(0, content.size - last.toInt()) else first.toInt()
                    val to = if (first.isEmpty()) content.size - 1 else minOf(content.size - 1, last.toInt())
                    request.responseHeaders.add("Content-Range", "bytes $from-$to/${content.size}")
                    request.answer(206, content.copyOfRange(from, to + 1))
                }
                else -> request.answer(200, content)
            }
        }
        server.createContext("/moved") { it.responseHeaders.add("Location", "/app.apk"); it.answer(302) }
        server.createContext("/broken") { it.answer(500) }
        server.start()
        val base = "http://127.0.0.1:${server.address.port}"
        val downloads = HttpDownloads(tlsOnly = false)
        val target = folder.root.resolve("x/file.apk")
        assertEquals("\"v1\"", downloads.file("$base/moved", target, null))
        assertTrue(target.readBytes().contentEquals(content))
        assertNull(downloads.file("$base/app.apk", target, "\"v1\""))
        assertEquals(setOf("arm64-v8a", "x86"), ApkContents.abis(downloads, "$base/app.apk"))
        val status = runCatching { downloads.text("$base/broken") }.exceptionOrNull() as HttpStatusException
        assertEquals(500, status.status)
    }
}
