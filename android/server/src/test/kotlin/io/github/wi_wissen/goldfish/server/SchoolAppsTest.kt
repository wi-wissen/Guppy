// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.server

import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** Apps by way of the school: against the original code of goldfish-os with its nginx.conf. */
class SchoolAppsTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val inventory = Inventory("r204", "07")
    private val sync = ServerSync(DeviceIdentity("abc123", "r204-07")) { emptyList() }
    private val url = "https://downloads.example.org/app.apk?key=example"
    private val signer = "ab".repeat(32)
    private val list = """{"version": 1, "apps": [{"package": "org.example.app", "source": "$url", "signer": "$signer"}]}"""

    @Before
    fun original() {
        SchoolServerProcess.assumeAvailable()
        val goldfish = File(System.getenv("GOLDFISH_OS"))
        assumeTrue("a goldfish-os without apps for tablets", File(goldfish, "server/goldfish_android.py").exists())
    }

    private fun paired(server: SchoolServerProcess): ServerState =
        sync.pair(ServerState.EMPTY, sync.inspect(server.address), server.adminPassword.toCharArray())

    private fun put(server: SchoolServerProcess, room: String, text: String) =
        assertEquals("true", server.page(jsonOf("command" to "tablets_put", "room" to room, "text" to text))["ok"].toString())

    private class Heard(val status: Int, val etag: String, val body: ByteArray)

    /** As the app does: asks again while the cache is still loading. */
    private fun AppCache.load(url: String, etag: String? = null, range: String? = null): Heard {
        repeat(100) {
            val heard = get(url, etag, range) { Heard(it.status, it.etag, it.content.readBytes()) }
            if (heard.status != 503) return heard
            Thread.sleep(200)
        }
        error("still loading")
    }

    @Test
    fun `ten tablets, one request to the internet`() {
        SchoolServerProcess(cache = true).use { server ->
            put(server, "", list)
            val apk = "PK\u0003\u0004".toByteArray() + Random.nextBytes(5_000_000)
            server.publish(url, apk)
            val state = paired(server)
            val apps = SchoolApps(state.pairing!!) { emptyList() }
            val known = apps.caches()
            assertEquals(listOf("r12-01"), known.map { it.name })
            val pool = Executors.newFixedThreadPool(10)
            val heard = List(10) { pool.submit<Heard> { apps.reach(known, "r12").single().load(url) } }.map { it.get(60, TimeUnit.SECONDS) }
            pool.shutdown()
            heard.forEach { assertArrayEquals(apk, it.body) }
            assertEquals(listOf(url), server.asked)

            val cache = apps.reach(known, "r204").single()
            assertEquals(304, cache.load(url, etag = heard[0].etag).status)
            val part = cache.load(url, range = "bytes=-100")
            assertEquals(206, part.status)
            assertArrayEquals(apk.copyOfRange(apk.size - 100, apk.size), part.body)
            assertEquals("only what the school's list names", 404, cache.load("https://downloads.example.org/other.apk").status)
            assertEquals(listOf(url), server.asked)
            for (log in listOf("access.log", "server.log")) assertTrue(log, "key=example" !in File(server.directory, log).readText())

            // Remembered for a day on which the server itself is off.
            assertEquals(known, ServerState.parse(state.withCaches(known).toBytes()).caches)
        }
    }

    @Test
    fun `hands out android json for the room`() {
        SchoolServerProcess().use { server ->
            server.state("settings.json", """{"distribute": true}""")
            put(server, "", """{"version": 1}""")
            put(server, "r204", list)
            val update = sync.run(paired(server), null, inventory).settings!!
            val taken = GoldfishConfig.parse(ConfigFile.ANDROID, update.files.getValue(ConfigFile.ANDROID)).getOrNull() as AndroidConfig
            assertEquals(listOf("org.example.app"), taken.apps.map { it.packageName })
            val other = sync.run(paired(server), null, Inventory("r1", "1")).settings!!
            assertTrue((GoldfishConfig.parse(ConfigFile.ANDROID, other.files.getValue(ConfigFile.ANDROID)).getOrNull() as AndroidConfig).apps.isEmpty())
        }
    }

    @Test
    fun `an app of the school itself`() {
        val apk = File(System.getenv("GOLDFISH_OS"), "server/tests/apks/app-2.apk").readBytes()
        SchoolServerProcess().use { server ->
            val apps = SchoolApps(paired(server).pairing!!) { emptyList() }
            assertEquals(emptyList<UploadedApp>(), apps.uploaded())
            val sent = server.page(
                jsonOf("command" to "tablets_upload", "data" to Base64.getEncoder().encodeToString(apk), "first" to true, "last" to true),
            )
            assertEquals("true", sent["unlisted"].toString())
            server.page(jsonOf("command" to "tablets_add", "room" to ""))
            val app = apps.uploaded()!!.single()
            assertEquals("org.example.school" to 2L, app.packageName to app.versionCode)
            val target = temporary.root.resolve("new/app.apk")
            apps.load(app, target)
            assertArrayEquals(apk, target.readBytes())
            val wrong = UploadedApp(app.packageName, app.versionCode, app.size, "0".repeat(64))
            assertEquals(ServerProblem.BAD_ANSWER, problem { apps.load(wrong, target) })
        }
    }

    @Test
    fun `without a cache, without the server`() {
        SchoolServerProcess().use { server ->
            val apps = SchoolApps(paired(server).pairing!!) { emptyList() }
            assertEquals(emptyList<KnownCache>(), apps.caches())
            // Somebody else at the address of a cache.
            assertTrue(apps.reach(listOf(KnownCache("r1-1", server.address, "0".repeat(64), "r1")), "r1").isEmpty())
            server.close()
            assertEquals(ServerProblem.UNREACHABLE, problem { apps.caches() })
            assertEquals(ServerProblem.UNREACHABLE, problem { apps.uploaded() })
        }
    }

    @Test
    fun `reads only what is right`() {
        fun cache(vararg more: Pair<String, Any>) =
            SchoolApps.cache(jsonOf(*(mapOf("name" to "r1-1", "address" to "r1-1.local", "fingerprint" to signer, "room" to "R1") + more).toList().toTypedArray()))
        assertEquals(KnownCache("r1-1", "r1-1.local", signer, "r1"), cache())
        assertNull(cache("address" to "a/b"))
        assertNull(cache("address" to 5))
        assertNull(cache("fingerprint" to "abc"))
        assertNull(SchoolApps.fingerprintOfPem("rubbish"))
    }
}
