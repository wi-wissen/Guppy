package io.github.wi_wissen.goldfish

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.wi_wissen.goldfish.apps.AndroidPackages
import io.github.wi_wissen.goldfish.apps.ApkContents
import io.github.wi_wissen.goldfish.apps.AppResult
import io.github.wi_wissen.goldfish.apps.AppUpdater
import io.github.wi_wissen.goldfish.apps.Downloads
import io.github.wi_wissen.goldfish.apps.DroppedApps
import io.github.wi_wissen.goldfish.apps.FDroid
import io.github.wi_wissen.goldfish.apps.GitHubReleases
import io.github.wi_wissen.goldfish.apps.HttpDownloads
import io.github.wi_wissen.goldfish.apps.HttpStatusException
import io.github.wi_wissen.goldfish.apps.InstallException
import io.github.wi_wissen.goldfish.apps.NetworkGate
import io.github.wi_wissen.goldfish.apps.NetworkWait.Companion.awaitSteady
import io.github.wi_wissen.goldfish.apps.NoSpaceException
import io.github.wi_wissen.goldfish.apps.PackageFacts
import io.github.wi_wissen.goldfish.apps.Packages
import io.github.wi_wissen.goldfish.apps.SchoolDownloads
import io.github.wi_wissen.goldfish.apps.SchoolNetwork
import io.github.wi_wissen.goldfish.apps.SigningBlock
import io.github.wi_wissen.goldfish.apps.StandardApps
import io.github.wi_wissen.goldfish.apps.forgetOldRemains
import io.github.wi_wissen.goldfish.apps.requireSpace
import io.github.wi_wissen.goldfish.config.AndroidApp
import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.config.AppSource
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.server.AppCache
import io.github.wi_wissen.goldfish.server.SentFile
import io.github.wi_wissen.goldfish.server.ServerException
import io.github.wi_wissen.goldfish.server.ServerProblem
import io.github.wi_wissen.goldfish.server.UploadedApp
import io.github.wi_wissen.goldfish.server.keepRules
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.DeviceSettings
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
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
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
        override suspend fun install(apk: File, facts: PackageFacts, parts: List<File>) {
            if (refuse) throw InstallException(1)
            installs += "${facts.packageName} ${facts.versionCode}"
            present[facts.packageName] = facts
            ours += facts.packageName
        }
        val ours = mutableSetOf<String>()
        override fun installedByUs() = ours.toSet()
        override suspend fun remove(packageName: String) {
            if (refuse) throw InstallException(1)
            ours -= packageName
            present -= packageName
        }
    }

    private class FakeDownloads(val files: MutableMap<String, String> = mutableMapOf()) : Downloads {
        val loaded = mutableListOf<String>()
        /** So many requests from now on find no network. */
        var broken = 0
        var asked = 0
        var tooLarge: String? = null
        private fun connect() {
            asked++
            if (broken > 0) {
                broken--
                throw IOException()
            }
        }
        override suspend fun text(url: String): String {
            connect()
            return files[url] ?: throw HttpStatusException(404)
        }
        override suspend fun file(url: String, target: File, etag: String?): String? {
            connect()
            if (url == tooLarge) throw NoSpaceException()
            val content = files[url] ?: throw HttpStatusException(404)
            if (etag == "mark $content") return null
            loaded += url
            target.parentFile!!.mkdirs()
            target.writeText(content)
            return "mark $content"
        }
        override suspend fun range(url: String, from: Long?, count: Int): Downloads.Part? = null
        override suspend fun redirect(url: String): String? = null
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

    /** A cache that has loaded [files] from the internet, or something else. */
    private class FakeCache(val files: MutableMap<String, String>) : AppCache {
        override val name = "r1-1"
        val asked = mutableListOf<String>()
        var loading = 0
        override fun <T> get(url: String, etag: String?, range: String?, use: (SentFile) -> T): T {
            asked += url
            val content = files[url]
            val status = when {
                loading-- > 0 -> 503
                content == null -> 404
                etag == "mark $content" -> 304
                else -> 200
            }
            val bytes = if (status == 200) content!!.toByteArray() else ByteArray(0)
            return use(SentFile(status, "mark $content", "", 5, bytes.size.toLong(), bytes.inputStream()))
        }
    }

    private fun throughSchool(android: String, network: SchoolNetwork, gate: NetworkGate = NetworkGate {}): AppUpdater {
        val config = ConfigStore(folder.root.resolve("config"), testBox())
        config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.ANDROID to """{"version": 1, "apps": [$android]}""")
        val school = SchoolDownloads(web, { network })
        return AppUpdater(
            packages, school, gate, folder.root.resolve("apk"), config::settings, "own", 5, "https://example.org/guppy",
            FDroid(school, listOf("arm64-v8a")), Random(1), school = school, abis = listOf("arm64-v8a"),
        )
    }

    private fun throughCache(android: String, cache: FakeCache) = throughSchool(android, SchoolNetwork(listOf(cache)))

    @Test
    fun `loads from the cache, not from the internet`() = runTest {
        val cache = FakeCache(mutableMapOf(url to "org.example.app 1 $SIGNER"))
        cache.loading = 3 // it hears "still loading" and asks again
        val updater = throughCache(listed, cache)
        updater.run()
        assertEquals(AppResult.UPDATED, updater.result())
        assertTrue(web.loaded.isEmpty())
        assertEquals(4, cache.asked.count { it == url })
        updater.run()
        assertEquals(AppResult.CURRENT, updater.result())
        // The mark is the publisher's own, so it counts without the cache too.
        web.files[url] = "org.example.app 1 $SIGNER"
        cache.files.clear()
        updater.run()
        assertEquals(AppResult.CURRENT, updater.result())
        assertTrue(web.loaded.isEmpty())
    }

    @Test
    fun `a file for other processors is not loaded from the internet once more`() = runTest {
        web.files[url] = "org.example.app 1 $SIGNER armeabi-v7a x86"
        val updater = throughCache(listed, FakeCache(web.files.toMutableMap()))
        repeat(2) {
            updater.run()
            assertEquals(AppResult.WRONG_PROCESSOR, updater.result())
        }
        assertTrue(web.loaded.isEmpty())
    }

    @Test
    fun `whatever is wrong with the cache, the internet is asked`() = runTest {
        for (wrong in listOf("rubbish", "org.example.app 7 ${"cd".repeat(32)}", "org.example.other 1 $SIGNER", null)) {
            packages.present.clear()
            web.loaded.clear()
            web.files[url] = "org.example.app 1 $SIGNER"
            val updater = throughCache(listed, FakeCache(if (wrong == null) mutableMapOf() else mutableMapOf(url to wrong)))
            updater.run()
            assertEquals(wrong, AppResult.UPDATED, updater.result())
            assertEquals(wrong, 1L, packages.present["org.example.app"]?.versionCode)
            assertEquals(wrong, listOf(url), web.loaded)
        }
    }

    @Test
    fun `a silent cache is asked once`() = runTest {
        var asked = 0
        val silent = object : AppCache {
            override val name = "r1-1"
            override fun <T> get(url: String, etag: String?, range: String?, use: (SentFile) -> T): T {
                asked++
                throw ServerException(ServerProblem.UNREACHABLE)
            }
        }
        web.files[url] = "org.example.app 1 $SIGNER"
        val updater = throughSchool(listed, SchoolNetwork(listOf(silent)))
        updater.run()
        assertEquals(AppResult.UPDATED, updater.result())
        assertEquals(1, asked)
        updater.run()
        assertEquals(2, asked)
    }

    @Test
    fun `without internet the reason names what the cache sent`() = runTest {
        val offline = object : Downloads {
            override suspend fun redirect(url: String): String? = null
            override suspend fun text(url: String) = throw IOException()
            override suspend fun file(url: String, target: File, etag: String?) = throw IOException()
            override suspend fun range(url: String, from: Long?, count: Int) = throw IOException()
        }
        val config = ConfigStore(folder.root.resolve("config"), testBox())
        config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.ANDROID to """{"version": 1, "apps": [$listed]}""")
        val school = SchoolDownloads(offline, { SchoolNetwork(listOf(FakeCache(mutableMapOf(url to "org.example.app 1 ${"cd".repeat(32)}")))) })
        val updater = AppUpdater(
            packages, school, { awaitCancellation() }, folder.root.resolve("apk"), config::settings, "own", 5, "", FDroid(school, emptyList()),
            school = school,
        )
        updater.runAtStart(immediately = true) // starts although the internet never comes
        assertEquals(AppResult.WRONG_SIGNER, updater.result())
        assertTrue(packages.installs.isEmpty())
    }

    @Test
    fun `what a start could not reach is tried again`() = runTest {
        web.files[url] = "org.example.app 1 $SIGNER"
        web.broken = 4 // the app and Guppy itself, twice
        val updater = updater(listed)
        updater.runAtStart(immediately = true)
        assertEquals(AppResult.UPDATED, updater.result())
        assertEquals("nothing is released", AppResult.CURRENT, updater.result("own"))
        assertEquals(75_000L, testScheduler.currentTime)
        assertTrue(updater.hasReached)

        web.broken = 1 // only the app
        val asked = web.asked
        updater.runAtStart(immediately = true)
        assertEquals(AppResult.CURRENT, updater.result())
        assertEquals("the app twice, Guppy itself once", 3, web.asked - asked)
        assertEquals(AppResult.CURRENT, updater.result("own"))
        assertEquals(90_000L, testScheduler.currentTime)

        web.broken = 100
        updater.runAtStart(immediately = true)
        assertEquals("not for ever", 90, web.broken)
        assertFalse("nothing was reached", updater.hasReached)
    }

    @Test
    fun `waits until the network has stopped changing`() = runTest {
        suspend fun wait(vararg changes: Pair<Long, Set<Int>>): Long {
            val networks = MutableStateFlow(emptySet<Int>())
            val start = testScheduler.currentTime
            val changing = backgroundScope.launch { changes.forEach { (after, now) -> delay(after); networks.value = now } }
            networks.awaitSteady()
            changing.cancel()
            return testScheduler.currentTime - start
        }
        assertEquals(6_000L, wait(1_000L to setOf(1)))
        assertEquals("another one", 13_000L, wait(0L to setOf(1), 2_000L to emptySet(), 6_000L to setOf(2)))
        assertEquals("one that never rests", 30_000L, wait(*Array(100) { (if (it == 0) 0L else 1_000L) to setOf(it) }))
    }

    @Test
    fun `a new app without signer must be the publisher's`() = runTest {
        val name = "org.example.free"
        val index = "https://f-droid.org/api/v1/packages/$name"
        val file = "https://f-droid.org/repo/${name}_3.apk"
        val answer = """{"suggestedVersionCode": 3, "packages": [{"versionCode": 3, "versionName": "3"}]}"""
        web.files[index] = answer
        web.files[file] = "$name 3 $SIGNER"
        // The cache sends another signer. Nothing in android.json could tell, but the file is not F-Droid's.
        val updater = throughCache("""{"package": "$name", "source": "fdroid"}""", FakeCache(mutableMapOf(index to answer, file to "$name 3 ${"cd".repeat(32)}")))
        updater.run()
        assertEquals(setOf(SIGNER), packages.present[name]?.signers)
        // Installed: from now on its signer counts, and the cache is enough.
        web.loaded.clear()
        packages.present[name] = PackageFacts(name, 2, "2", setOf(SIGNER))
        throughCache("""{"package": "$name", "source": "fdroid"}""", FakeCache(mutableMapOf(index to answer, file to "$name 3 $SIGNER"))).run()
        assertEquals(3L, packages.present[name]?.versionCode)
        assertTrue(web.loaded.isEmpty())
    }

    @Test
    fun `installs what the school has uploaded`() = runTest {
        val own = """{"package": "org.example.app", "source": "server", "signer": "$SIGNER"}"""
        suspend fun check(expected: AppResult, vararg apps: UploadedApp, content: String = "") {
            val updater = throughSchool(own, SchoolNetwork(uploaded = apps.toList(), load = { _, file -> file.writeText(content) }))
            updater.run()
            assertEquals(expected, updater.result())
        }
        fun app(version: Long) = UploadedApp("org.example.app", version, 1, "")
        folder.root.resolve("apk").mkdirs()
        check(AppResult.NOT_FOUND)
        check(AppResult.WRONG_SIGNER, app(1), content = "org.example.app 1 ${"cd".repeat(32)}")
        check(AppResult.UPDATED, app(1), content = "org.example.app 1 $SIGNER")
        check(AppResult.CURRENT, app(1))
        check(AppResult.UPDATED, app(2), content = "org.example.app 2 $SIGNER")
        check(AppResult.OLDER, app(1))
        val without = throughSchool(own, SchoolNetwork())
        without.run()
        assertEquals(AppResult.NO_SERVER, without.result())
    }

    /** [stored]: android.json on the tablet, null: something stored is damaged. */
    private suspend fun dropped(stored: String?, kiosk: Set<String> = emptySet(), also: List<String> = emptyList()): Set<String> {
        packages.present.clear()
        packages.ours.clear()
        for (name in listOf("org.example.app", "org.example.other", "com.android.chrome", "own") + also) {
            packages.present[name] = PackageFacts(name, 1, "1", setOf(SIGNER))
        }
        packages.ours += listOf("org.example.app", "org.example.other", "own") + also
        val before = packages.present.keys.toSet()
        val config = {
            stored?.let { GoldfishConfig.parse(ConfigFile.ANDROID, it.toByteArray()).getOrNull() as? AndroidConfig }?.let(StandardApps::resolve)
        }
        DroppedApps(packages, config, { kiosk }, "own").remove()
        return before - packages.present.keys
    }

    @Test
    fun `removes what it installed and the list no longer names`() = runTest {
        val app = """{"package": "org.example.app", "source": "fdroid"}"""
        assertEquals(setOf("org.example.other"), dropped("""{"version": 1, "apps": [$app]}"""))
        // Not the browser, which came with the tablet, and never Guppy.
        assertEquals(setOf("org.example.app", "org.example.other"), dropped("""{"version": 1, "apps": []}"""))
    }

    @Test
    fun `removes nothing while a file is damaged, nor an app of the kiosk`() = runTest {
        for (stored in listOf(null, "", "{", """{"version": 1, "apps": [{"package": "x"}]}""")) {
            assertEquals(stored, emptySet<String>(), dropped(stored))
        }
        val both = """["org.example.app", "org.example.other"]"""
        assertEquals(emptySet<String>(), dropped("""{"version": 1, "apps": [], "kiosk": {"enabled": true, "packages": $both}}"""))
        assertEquals(setOf("org.example.other"), dropped("""{"version": 1, "apps": []}""", kiosk = setOf("org.example.app")))
        // The search for updates runs during lessons.
        packages.ours += "org.example.other"
        packages.present["org.example.other"] = PackageFacts("org.example.other", 1, "1", setOf(SIGNER))
        updater("").run()
        assertTrue("org.example.other" in packages.present)
    }

    @Test
    fun `an app of the standard list goes when it is not wanted any more`() = runTest {
        val standard = listOf("org.fossify.math", "org.fossify.musicplayer")
        val others = setOf("org.example.app", "org.example.other")
        assertEquals("no list of the school", others, dropped("""{"version": 1}""", also = standard))
        assertEquals(others + "org.fossify.musicplayer", dropped("""{"version": 1, "remove": ["music"]}""", also = standard))
        assertEquals(setOf("org.example.other"), dropped("""{"version": 1, "add": [{"package": "org.example.app", "source": "fdroid"}]}""", also = standard))
        assertEquals(others + standard, dropped("""{"version": 1, "apps": []}""", also = standard))
        val large = listOf("dev.daijro.honeydew")
        assertEquals("on request", others, dropped("""{"version": 1, "extra": ["music-studio"]}""", also = large))
        assertEquals("not asked for any more", others + large, dropped("""{"version": 1}""", also = large))
    }

    @Test
    fun `an app Android does not remove stays without harm`() = runTest {
        packages.refuse = true
        assertEquals(emptySet<String>(), dropped("""{"version": 1, "apps": []}"""))
    }

    @Test
    fun `finds the signature block of an APK`() = runTest {
        fun little(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        fun part(vararg contents: ByteArray) = contents.fold(ByteArray(0), ByteArray::plus).let { little(4).putInt(it.size).array() + it }
        val certificate = "a certificate".toByteArray()
        val signer = AndroidPackages.sha256(certificate)
        fun apk(id: Int): ByteArray {
            val value = part(part(part(part(ByteArray(8)), part(part(certificate))), part(), part()))
            val pair = little(12).putLong(4L + value.size).putInt(id).array() + value
            val length = little(8).putLong(pair.size + 24L).array()
            val block = length + pair + length + "APK Sig Block 42".toByteArray()
            return ByteArray(100) { 1 } + block + ByteArray(30) + little(22).putInt(0x06054b50).putInt(16, 100 + block.size).array()
        }
        val file = folder.newFile("a.apk")
        fun publisher(data: ByteArray) = object : Downloads by web {
            override suspend fun range(url: String, from: Long?, count: Int) =
                Downloads.Part(from!!, data.size.toLong(), data.copyOfRange(from.toInt(), from.toInt() + count))
        }
        val good = apk(0x7109871a)
        file.writeBytes(good)
        assertEquals(100L, SigningBlock.of(file)?.start)
        assertTrue(SigningBlock.isPublishers(file, setOf(signer), publisher(good), url))
        assertFalse("Android reports another signer", SigningBlock.isPublishers(file, setOf(SIGNER), publisher(good), url))
        assertFalse(SigningBlock.isPublishers(file, setOf(signer), publisher(good + 0), url))
        assertFalse(SigningBlock.isPublishers(file, setOf(signer), publisher(good.copyOf().also { it[130] = 9 }), url))
        assertFalse("no answer in parts", SigningBlock.isPublishers(file, setOf(signer), web, url))
        file.writeBytes(apk(0x42726577)) // only padding: Android would believe the old signature
        assertNull(SigningBlock.of(file))
        for (size in good.indices) {
            file.writeBytes(good.copyOf(size))
            assertNull(SigningBlock.of(file))
        }
    }

    @Test
    fun `what the server does not mention stays as the setup has left it`() {
        var here = """{"version": 1, "factory_reset_accounts": ["123456789012345678901"],
            "home": {"dock": ["org.example.setup"]}, "kiosk": {"enabled": false, "packages": ["org.example.app"]}}""".toByteArray()
        var note: ByteArray? = null
        fun take(sent: String, stored: Boolean = true): JSONObject {
            val (merged, next) = keepRules("{\"version\": 1$sent}".toByteArray(), here, note)
            note = next
            if (stored) here = merged
            return JSONObject(merged.decodeToString())
        }
        fun dock(file: JSONObject) = file.getJSONObject("home").getJSONArray("dock").getString(0)
        val kept = take(""", "apps": []""")
        assertEquals("123456789012345678901", kept.getJSONArray("factory_reset_accounts").getString(0))
        assertFalse("the setup said nothing", kept.has("app_sets"))
        assertFalse("the server decides", kept.has("kiosk"))
        assertEquals("org.example.setup", dock(kept))

        val sets = """, "app_sets": [{"name": "Test", "items": ["org.example.app"]}]"""
        val said = take(""", "factory_reset_accounts": [], "home": {"dock": ["org.example.one"]}$sets""")
        assertEquals(0, said.getJSONArray("factory_reset_accounts").length())
        assertEquals("org.example.one", dock(said))
        assertEquals("Test", said.getJSONArray("app_sets").getJSONObject(0).getString("name"))
        assertEquals("org.example.two", dock(take(""", "home": {"dock": ["org.example.two"]}""")))

        take(""", "home": {"dock": ["org.example.three"]}""", stored = false) // switched off in between
        here = JSONObject(here.decodeToString()).put("kiosk", JSONObject().put("enabled", false)).toString().toByteArray() // an admin
        val removed = take("")
        assertEquals("as the setup said, not as the server did", "org.example.setup", dock(removed))
        assertFalse(removed.has("app_sets"))

        here = """{"version": 1, "home": {"dock": ["org.example.again"]}}""".toByteArray() // set up again
        assertEquals("org.example.again", dock(take("")))
        assertEquals("org.example.again", dock(take("")))
        assertFalse(JSONObject(keepRules("""{"version": 1}""".toByteArray(), null, null).first.decodeToString()).has("home"))
    }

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
            override suspend fun redirect(url: String): String? = null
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

    @Test
    fun `the newest release at GitHub`() = runTest {
        val leadsTo = mutableMapOf<String, String>()
        val files = mutableMapOf<String, String>()
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        server.createContext("/") { request ->
            val path = request.requestURI.path
            asked += "${request.requestMethod} $path"
            val content = files[path]?.toByteArray()
            val known = request.requestHeaders.getFirst("If-None-Match") == "\"$path\""
            request.responseHeaders.add("ETag", "\"$path\"")
            leadsTo[path]?.let { request.responseHeaders.add("Location", it) }
            val status = when {
                path == "/busy/app/releases/latest" -> 429
                path in leadsTo -> 302
                path == "/plain/app/releases/latest" -> 200
                content == null -> 404
                known -> 304
                else -> 200
            }
            val body = content.takeIf { status == 200 && request.requestMethod == "GET" }
            request.sendResponseHeaders(status, body?.size?.toLong() ?: -1)
            body?.let(request.responseBody::write)
            request.close()
        }
        server.start()
        val base = "http://127.0.0.1:${server.address.port}"
        val github = GitHubReleases(HttpDownloads(tlsOnly = false), base)
        suspend fun find(repository: String, file: String = "app-{version}-arm.apk") = try {
            github.find(AppSource.GitHubRelease(repository, file)).removePrefix(base)
        } catch (e: HttpStatusException) {
            e.status
        }

        // GitHub itself leaves out prereleases: "latest" leads past them.
        leadsTo["/school/app/releases/latest"] = "$base/school/app/releases/tag/v0.5.6"
        assertEquals("/school/app/releases/download/v0.5.6/app-0.5.6-arm.apk", find("school/app"))
        leadsTo["/beta/app/releases/latest"] = "/beta/app/releases/tag/0.0.2-beta"
        assertEquals("a tag without v, an address without the host", "/beta/app/releases/download/0.0.2-beta/app-0.0.2-beta-arm.apk", find("beta/app"))
        leadsTo["/old/name/releases/latest"] = "$base/school/app/releases/latest"
        assertEquals("a project with a new name", "/school/app/releases/download/v0.5.6/app-0.5.6-arm.apk", find("old/name"))

        leadsTo["/none/app/releases/latest"] = "$base/none/app/releases"
        assertEquals("only prereleases, or none at all", 404, find("none/app"))
        assertEquals("no such project", 404, find("no/project"))
        assertEquals("a page instead", 404, find("plain/app"))
        for (tag in listOf("v1%2F..%2Fx", "v1.0%20beta", "v1?x=1", ".", "", "v0.0.2-beta-nightly.20261226.1", "1".repeat(80))) {
            leadsTo["/odd/app/releases/latest"] = "$base/odd/app/releases/tag/$tag"
            assertEquals(tag, 404, find("odd/app"))
        }
        for (elsewhere in listOf("https://example.org/school/app/releases/tag/v9", "$base.example.org/school/app/releases/tag/v9", "http://[")) {
            leadsTo["/odd/app/releases/latest"] = elsewhere
            assertEquals(elsewhere, 404, find("odd/app"))
        }
        leadsTo["/odd/app/releases/latest"] = "$base/odd/app/releases/latest"
        assertEquals("in a circle", 404, find("odd/app"))
        assertEquals("too many questions", 429, find("busy/app"))

        // The whole way, by way of a school without a cache.
        val config = ConfigStore(folder.root.resolve("config"), testBox())
        config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.ANDROID to """{"version": 1, "apps": [$listed]}""")
        var app = AndroidApp("org.example.app", AppSource.GitHubRelease("school/app", "app-{version}-arm.apk"), SIGNER)
        val direct = HttpDownloads(tlsOnly = false)
        val school = SchoolDownloads(direct, { SchoolNetwork() })
        val updater = AppUpdater(
            packages, school, {}, folder.root.resolve("apk"),
            { config.settings()!!.let { DeviceSettings(it.device, it.android.copy(apps = listOf(app)), it.network, it.desktop) } },
            "own", 5, "", FDroid(school, listOf("arm64-v8a")), Random(1), school = school, abis = listOf("arm64-v8a"), github = GitHubReleases(school, base),
        )
        suspend fun result(): AppResult? {
            updater.run()
            return updater.result()
        }
        files["/school/app/releases/download/v0.5.6/app-0.5.6-arm.apk"] = "org.example.app 56 $SIGNER"
        assertEquals(AppResult.UPDATED, result())
        assertEquals(AppResult.CURRENT, result())
        leadsTo["/school/app/releases/latest"] = "$base/school/app/releases/tag/v0.6.0"
        assertEquals("the release has no such file yet", AppResult.NOT_FOUND, result())
        files["/school/app/releases/download/v0.6.0/app-0.6.0-arm.apk"] = "org.example.app 60 ${"cd".repeat(32)}"
        assertEquals("somebody else has signed it", AppResult.WRONG_SIGNER, result())
        files["/school/app/releases/download/v0.6.0/app-0.6.0-arm.apk"] = "org.example.app 60 $SIGNER"
        assertEquals(AppResult.UPDATED, result())
        assertEquals(60L, packages.present["org.example.app"]?.versionCode)
        leadsTo["/school/app/releases/latest"] = "$base/school/app/releases/tag/v0.5.6"
        assertEquals("a release was taken back", AppResult.CURRENT, result().takeIf { packages.present["org.example.app"]?.versionCode == 60L })
        app = app.copy(source = AppSource.GitHubRelease("busy/app", "app.apk"))
        assertEquals("tried again later", AppResult.NO_CONNECTION, result())
        asked.clear()
        app = app.copy(source = AppSource.GitHubRelease("school/app", "app.apk"), signer = null)
        assertEquals("never without the signer", AppResult.WRONG_SIGNER, result())
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `a large file goes on where it broke off`() = runTest {
        val content = Random(3).nextBytes(500_000)
        var mark = "\"one\""
        var gives = 200_000 // so many bytes, then the line is dead
        var knowsRanges = true
        val asked = mutableListOf<String?>()
        server.createContext("/large.apk") { request ->
            val range = request.requestHeaders.getFirst("Range").also(asked::add)?.takeIf { knowsRanges }
            val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
            request.responseHeaders.add("ETag", mark)
            if (range != null) request.responseHeaders.add("Content-Range", "bytes $from-${content.size - 1}/${content.size}")
            request.sendResponseHeaders(if (range == null) 200 else 206, (content.size - from).toLong())
            runCatching {
                request.responseBody.write(content, from, minOf(gives, content.size - from))
                request.responseBody.flush()
            }
            request.close()
        }
        server.start()
        val address = "http://127.0.0.1:${server.address.port}/large.apk"
        val target = folder.root.resolve("large/app.apk")
        // Each time another one, as after a restart.
        suspend fun load() = runCatching { HttpDownloads(tlsOnly = false, resumeFrom = 1000).file(address, target, null) }.getOrNull()
        fun part() = folder.root.resolve("large/app.apk.part").length().toInt()

        assertNull(load())
        val first = part()
        assertTrue("$first", first in 1..200_000)
        assertFalse("never a half file under the right name", target.exists())
        gives = content.size
        assertEquals(mark, load())
        assertEquals(listOf(null, "bytes=$first-"), asked)
        assertTrue(target.readBytes().contentEquals(content))
        assertEquals("nothing is left over", listOf("app.apk"), folder.root.resolve("large").list()!!.toList())

        for (change in listOf({ mark = "\"two\"" }, { knowsRanges = false })) {
            target.delete()
            gives = 200_000
            assertNull(load())
            assertTrue(part() > 0)
            change()
            content.reverse()
            gives = content.size
            assertEquals("another file, or a server that cannot do it: from the beginning", mark, load())
            assertTrue(target.readBytes().contentEquals(content))
        }

        folder.root.resolve("large/app.apk.part").writeText("x")
        folder.root.resolve("large").forgetOldRemains(60_000)
        assertEquals(1, part())
        folder.root.resolve("large/app.apk.part").setLastModified(System.currentTimeMillis() - 120_000)
        folder.root.resolve("large").forgetOldRemains(60_000)
        assertEquals(0, part())
    }

    @Test
    fun `an app for which there is no room harms no other`() = runTest {
        val file = folder.root.resolve("x.apk")
        file.requireSpace(1000)
        assertTrue(runCatching { file.requireSpace(file.parentFile!!.usableSpace / 2) }.exceptionOrNull() is NoSpaceException)
        web.files["https://example.org/other.apk"] = "org.example.other 1 $SIGNER"
        web.tooLarge = url
        val updater = updater("""$listed, {"package": "org.example.other", "source": "https://example.org/other.apk", "signer": "$SIGNER"}""")
        updater.run()
        assertEquals(AppResult.NO_SPACE, updater.result())
        assertEquals(AppResult.UPDATED, updater.result("org.example.other"))
    }

    @Test
    fun `large apps have an updater of their own`() = runTest {
        val config = ConfigStore(folder.root.resolve("config"), testBox())
        config.fill(ConfigFile.DEVICE to DEVICE_JSON, ConfigFile.ANDROID to """{"version": 1, "apps": [$listed, {"package": "org.example.other", "source": "https://example.org/other.apk", "signer": "$SIGNER"}]}""")
        web.files[url] = "org.example.app 1 $SIGNER"
        web.files["https://example.org/other.apk"] = "org.example.other 1 $SIGNER"
        val atRest = MutableStateFlow(false)
        val large = AppUpdater(
            packages, web, {}, folder.root.resolve("apk-large"), config::settings, "own", 0, "", FDroid(web, listOf("arm64-v8a")), Random(1),
            abis = listOf("arm64-v8a"), mine = { it.packageName == "org.example.app" }, updatesItself = false, mayInstall = { atRest.first { it } },
        )
        val search = launch { large.run() }
        testScheduler.runCurrent()
        assertEquals("loaded, but not installed in the middle of a reset", AppResult.LOADING, large.result())
        assertTrue(packages.installs.isEmpty())
        atRest.value = true
        search.join()
        assertEquals(mapOf("org.example.app" to AppResult.UPDATED), large.status.value.results)
        assertEquals(listOf("org.example.app 1"), packages.installs)
    }
}
