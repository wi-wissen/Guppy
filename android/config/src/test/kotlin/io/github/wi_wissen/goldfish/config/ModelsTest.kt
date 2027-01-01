// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.EdECPoint
import java.security.spec.EdECPrivateKeySpec
import java.security.spec.EdECPublicKeySpec
import java.security.spec.NamedParameterSpec
import java.util.Random

class ModelsTest {
    private inline fun <reified T : ConfigModel> valid(name: String, path: String = "valid/$name"): T {
        val file = Fixtures.files.single { it.path == path }.name
        return requireNotNull(GoldfishConfig.parse(file, Fixtures.bytes(path)).getOrNull()) as T
    }

    private inline fun <reified T : ConfigModel> parse(name: String, text: String): T =
        requireNotNull(GoldfishConfig.parse(name, text.toByteArray()).getOrNull()) as T

    @Test
    fun device() {
        assertEquals(DeviceConfig("r204", "07"), valid<DeviceConfig>("device.json"))
        assertEquals("r204-07", valid<DeviceConfig>("device.json").name)
        assertEquals(DeviceConfig("r204", "01", DeviceRole.TEACHER, "2026.12.20.1", loginScreen = true), valid<DeviceConfig>("device-teacher.json"))
        assertEquals("r1-1", valid<DeviceConfig>("device-utf16le-crlf.json").name)
        assertEquals("r1-1", valid<DeviceConfig>("device-key-twice.json").name)
    }

    @Test
    fun admin() {
        val both = valid<AdminConfig.Passwords>("admin.json")
        assertEquals("example-Tür \"4\" \\ ' $(id)", both.password)
        assertEquals("example-für den Tresor", both.mainPassword)
        val main = valid<AdminConfig.Passwords>("admin-main-only.json")
        assertNull(main.password)
        assertEquals("zwölf-stark-", main.mainPassword)
        val hashes = valid<AdminConfig.Hashes>("admin-hashes.json")
        assertTrue(hashes.passwordHash.startsWith("$6$"))
        assertTrue(hashes.mainHash!!.startsWith("\$y$"))
    }

    @Test
    fun network() {
        val wifi = requireNotNull(valid<NetworkConfig>("network.json").wifi)
        assertEquals("Schule für alle", wifi.ssid)
        assertEquals("example-wifi", wifi.password)
        assertTrue(wifi.hidden)
        val open = requireNotNull(valid<NetworkConfig>("network-open.json").wifi)
        assertNull(open.password)
        assertFalse(open.passwordStripped)
        assertTrue(requireNotNull(valid<NetworkConfig>("network-stored.json").wifi).passwordStripped)
        assertNull(valid<NetworkConfig>("network-none.json").wifi)
    }

    @Test
    fun netdrives() {
        val services = valid<NetdrivesConfig>("netdrives.json").services
        assertEquals(listOf("Schulserver", "Nextcloud"), services.map { it.name })
        assertEquals("SCHULE", services[0].domain)
        assertEquals(Netdrive("Eigene Dateien", "smb://server.example.org/{user}", true), services[0].drives[0])
        assertEquals(1, valid<NetdrivesConfig>("netdrives-bare-list.json").services.size)
    }

    @Test
    fun desktop() {
        assertEquals(
            DesktopConfig(
                listOf(Bookmark("Schule", "https://example.org/a?b=c#d"), Bookmark("Intern", "http://server")),
                "Schule.jpg", Pointer(0.5, -1.0), DesktopLayout.DOCK,
                Appearance(Style.DARK, Accent.ORANGE, "mountains-stars"),
            ),
            valid<DesktopConfig>("desktop.json"),
        )
    }

    @Test
    fun home() {
        val config = valid<AndroidConfig>("android-home.json")
        val home = requireNotNull(config.home)
        assertEquals(listOf("com.android.chrome", "https://anton.app/"), home.dock)
        assertEquals(HomeEntry.Item("https://lernsax.example.org/start?school=1"), home.entries[1])
        assertEquals(HomeEntry.Folder("Mathe", listOf("org.geogebra.android", "https://mathe.example.org", "de.rwth_aachen.phyphox")), home.entries[2])
        assertEquals(
            listOf(
                "com.android.chrome", "https://anton.app/", "org.localsend.localsend_app", "https://lernsax.example.org/start?school=1",
                "org.geogebra.android", "https://mathe.example.org", "de.rwth_aachen.phyphox", "org.kiwix.kiwixmobile",
            ),
            home.items,
        )
        assertEquals(
            listOf("https://mathe.example.org", "de.rwth_aachen.phyphox", "org.kiwix.kiwixmobile"),
            home.missing(
                setOf("com.android.chrome", "org.localsend.localsend_app", "org.geogebra.android"),
                listOf("https://anton.app", "https://lernsax.example.org/start?school=1"),
            ),
        )
        assertEquals(listOf("Klassenarbeit", "Lesezeit", "Nur Übungsseiten"), config.appSets.map { it.name })
        assertEquals("websites alone are a list too", listOf("https://anton.app/", "https://mathe.example.org"), config.appSets.last().items)
        assertEquals(listOf("org.kiwix.kiwixmobile"), valid<AndroidConfig>("android-home-only.json").home?.items)
        assertEquals(HomeLayout(), valid<AndroidConfig>("android-home-empty.json").home)
        assertEquals(null, AndroidConfig().home)
    }

    /** The limits are a guard. What a large school writes must fit into the file. */
    @Test
    fun manySetsFitIntoTheFile() {
        fun items(count: Int, name: String) = (0 until count).joinToString { "\"org.example.$name.${"$it".padStart(12, 'a')}\"" }
        val sets = (0 until 100).joinToString { """{"name": "${"$it".padStart(40, 'ä')}", "items": [${items(60, "sets")}]}""" }
        val bytes = """{"version": 1, "home": {"pages": [[${items(200, "page")}]]}, "app_sets": [$sets]}""".toByteArray()
        assertEquals(emptyList<Problem>(), GoldfishConfig.parse("android.json", bytes).problemsOrEmpty)
        assertTrue("${bytes.size}", bytes.size < GoldfishConfig.MAX_JSON_BYTES * 9 / 10)
    }

    @Test
    fun oneAddressInTwoWays() {
        assertEquals(WebAddress.key("https://Anton.app:443"), WebAddress.key("https://anton.app/"))
        assertEquals("https://anton.app/A?b", WebAddress.key("https://anton.app/A?b"))
        assertEquals("org.example.app", WebAddress.key("org.example.app"))
        assertEquals("anton.app", WebAddress.host("https://anton.app/schule"))
    }

    @Test
    fun android() {
        val config = valid<AndroidConfig>("android.json")
        val signer = "0123456789abcdef".repeat(4)
        assertEquals(
            listOf(
                AndroidApp("org.localsend.localsend_app", AppSource.FDroid, null),
                AndroidApp("org.example.app", AppSource.Https("https://downloads.example.org:8443/app.apk?v=1"), signer, notifications = true),
                AndroidApp("org.example.School", AppSource.SchoolServer, signer),
            ),
            config.apps,
        )
        assertEquals(Kiosk(true, listOf("org.example.app", "com.android.chrome")), config.kiosk)
        assertEquals(listOf("100000000000000000001"), config.factoryResetAccounts)
        assertTrue(config.themedIcons)
        assertEquals(AndroidConfig(), valid<AndroidConfig>("android-defaults.json"))
    }

    /** The example with Brave: what the app hands to Android. */
    @Test
    fun appSettings() {
        val (localSend, brave) = valid<AndroidConfig>("android-brave.json").apps
        assertTrue(localSend.settings.isEmpty())
        assertEquals(false, brave.settings["BraveAIChatEnabled"])
        assertEquals(2, brave.settings["TosDialogBehavior"])
        assertEquals(listOf("chrome://flags"), brave.settings["URLBlocklist"])
        assertTrue("URLBlocklist" in brave.toString() && "chrome://flags" !in brave.toString())
    }

    @Test
    fun webApps() {
        val config = valid<AndroidConfig>("android-web-apps.json")
        assertEquals(
            listOf(
                WebApp("https://anton.app/", "ANTON", listOf("login.example.org", "video.example.org")),
                WebApp("https://www.lernsax.de"),
                WebApp("https://meet.example.org/room", open = OpenIn.BROWSER),
                WebApp("http://plan.r204.example.org:8080/plan?class=7a", open = OpenIn.WINDOW),
            ),
            config.webApps,
        )
        assertEquals(Kiosk(true, emptyList(), listOf("https://ANTON.app", "https://www.example.org/")), config.kiosk)
    }

    @Test
    fun addressesOfWebsites() {
        val same = listOf("https://anton.app/", "https://Anton.APP", "https://anton.app:443/", "https://anton.app:")
        assertEquals(setOf("https://anton.app/"), same.map(WebAddress::key).toSet())
        assertEquals("http://a.de:443/?Q=A#B", WebAddress.key("http://A.de:443?Q=A#B"))
        assertEquals("http://a.de/B", WebAddress.key("http://a.de:80/B"))
        assertEquals("ftp://A.de", WebAddress.key("ftp://A.de"))
        assertEquals("anton.app", WebAddress.host("https://u:p@Anton.app:1/x@y"))
        listOf("", "anton.app", "https://", "javascript:https://a.de", "https:///a", " https://a.de").forEach { assertEquals(it, null, WebAddress.host(it)) }
    }

    @Test
    fun server() {
        assertEquals("r12-01", valid<ServerConfig>("server.json").server)
    }

    /** The seed and the public key of the file belong together: a signature of one fits the other. */
    @Test
    fun schoolKey() {
        val key = valid<ClassroomConfig>("classroom-test-only-key.json").privateKey!!
        val crlf = valid<ClassroomConfig>("classroom-crlf-test-only-key.json").privateKey!!
        assertEquals(key.privateKeyPem, crlf.privateKeyPem)
        assertEquals("ssh-ed25519", key.public.line.substringBefore(' '))
        assertTrue(key.public.fingerprint().matches(Regex("SHA256:[A-Za-z0-9+/]{43}")))
        assertNotSame(key.seed, key.seed)

        val point = key.publicKey
        val odd = point[31].toInt() and 0x80 != 0
        val y = java.math.BigInteger(1, point.also { it[31] = (it[31].toInt() and 0x7f).toByte() }.reversedArray())
        val factory = KeyFactory.getInstance("Ed25519")
        val signature = Signature.getInstance("Ed25519").run {
            initSign(factory.generatePrivate(EdECPrivateKeySpec(NamedParameterSpec.ED25519, key.seed)))
            update(byteArrayOf(1, 2, 3))
            sign()
        }
        Signature.getInstance("Ed25519").run {
            initVerify(factory.generatePublic(EdECPublicKeySpec(NamedParameterSpec.ED25519, EdECPoint(odd, y))))
            update(byteArrayOf(1, 2, 3))
            assertTrue(verify(signature))
        }
        assertArrayEquals(key.public.publicBlob.takeLast(32).toByteArray(), key.publicKey)
        assertNull(SchoolKey.parse("no key"))
    }

    /** What a tablet stores is read back, with and without the parts it need not have. */
    @Test
    fun classroom() {
        val public = valid<ClassroomConfig>("classroom-public.json")
        assertNull(public.privateKey)
        assertNull(public.lockedKey)
        val shared = valid<ClassroomConfig>("classroom-shared-test-only-key.json")
        val stored = valid<ClassroomConfig>("classroom-stored-test-only-key.json")
        for (config in listOf(public, shared, stored)) {
            assertEquals(stored.privateKey!!.public, config.publicKey)
            val again = parse<ClassroomConfig>("classroom.json", config.toBytes().decodeToString())
            assertEquals(config.publicKey, again.publicKey)
            assertEquals(config.lockedKey?.pem, again.lockedKey?.pem)
            assertEquals(config.privateKey?.privateKeyPem, again.privateKey?.privateKeyPem)
        }
        assertNull("nothing was decrypted", shared.lockedKey!!.opened(shared.lockedKey.encrypted))
    }

    @Test
    fun toStringHidesSecrets() {
        val dir = "packages/full"
        val files = ConfigFile.entries.associateWith { Fixtures.bytes("$dir/${it.fileName}") }
        val picture = Fixtures.bytes("$dir/school.png")
        val text = requireNotNull(GoldfishConfig.parsePackage(files, Wallpaper(picture.size.toLong(), picture)).getOrNull()).let {
            // The parts too: a log may print only one of them.
            listOf(it, it.admin, it.network, it.classroom, it.classroom?.privateKey, it.classroom?.publicKey, it.server).joinToString("\n")
        }
        val pairing = requireNotNull((GoldfishConfig.parse("server.json", files.getValue(ConfigFile.SERVER)).getOrNull() as ServerConfig).pairingKey)
        for (secret in listOf("example-secret", "example-wifi", pairing, "PRIVATE KEY")) assertFalse(secret, secret in text)
        assertFalse("token" in AppSource.Https("https://example.org/a?token=1").toString())
    }

    @Test
    fun unknownAndTooLargeFiles() {
        for (name in listOf("Device.json", "device.json ", "../device.json", "wallpaper", "")) {
            assertEquals(ProblemCode.UNKNOWN_FILE, GoldfishConfig.parse(name, ByteArray(0)).problemsOrEmpty.single().code)
        }
        val start = "{\"version\": 1}".toByteArray()
        val fits = start + ByteArray(GoldfishConfig.MAX_JSON_BYTES - start.size) { ' '.code.toByte() }
        assertTrue(GoldfishConfig.parse("network.json", fits) is ConfigResult.Ok)
        assertEquals(ProblemCode.TOO_LARGE, GoldfishConfig.parse("network.json", fits + 32).problemsOrEmpty.single().code)
        val huge = Wallpaper(GoldfishConfig.MAX_WALLPAPER_BYTES + 1L, byteArrayOf(-1, -40, -1, 0, 0, 0, 0, 0))
        assertEquals(ProblemCode.TOO_LARGE, GoldfishConfig.checkWallpaper(huge).single().code)
        assertEquals(ProblemCode.PICTURE, GoldfishConfig.checkWallpaper(Wallpaper(3, ByteArray(3))).single().code)
    }

    @Test
    fun manyProblemsStayAShortList() {
        val text = "{\"version\": 1, \"apps\": [${List(20_000) { "1" }.joinToString(",")}]}"
        assertEquals(100, GoldfishConfig.parse("android.json", text.toByteArray()).problemsOrEmpty.size)
    }

    /** Damaged files must give problems, never an exception. */
    @Test
    fun damagedFilesNeverThrow() {
        val random = Random(1)
        for (case in Fixtures.files) {
            val original = Fixtures.bytes(case.path)
            repeat(200) {
                val bytes = original.copyOf(if (it % 4 == 0) random.nextInt(original.size + 1) else original.size)
                repeat(1 + random.nextInt(3)) { _ ->
                    if (bytes.isNotEmpty()) bytes[random.nextInt(bytes.size)] = "\"\\{}[],:0e-.\n@#?\u0000 u".random2(random)
                }
                val result = GoldfishConfig.parse(case.name, bytes)
                if (result is ConfigResult.Invalid) assertTrue(result.problems.isNotEmpty())
                assertTrue(result.toString().isNotEmpty())
            }
        }
    }

    private fun String.random2(random: Random): Byte = this[random.nextInt(length)].code.toByte()

    @Test
    fun problemTexts() {
        val problem = Problem("network.json", 3, ProblemCode.VALUE, "wrong.", "falsch.")
        assertEquals("network.json, line 3: wrong.", problem.text(german = false))
        assertEquals("network.json, Zeile 3: falsch.", problem.text(german = true))
        assertEquals("network.json: wrong.", problem.copy(line = 0).text(german = false))
    }

    @Test
    fun parseHelperChecksTheType() {
        assertEquals("x9-3", parse<DeviceConfig>("device.json", """{"version":true,"room":" X9 ","number":"3"}""").name)
    }
}
