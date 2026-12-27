package io.github.wi_wissen.goldfish

import android.content.Context
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.classroom.AndroidJpeg
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.Blocks
import io.github.wi_wissen.goldfish.classroom.PublicRoutes
import io.github.wi_wissen.goldfish.classroom.WebfilterSettings
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.LocalState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import java.net.InetAddress

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BlocksTest {
    @get:Rule val folder = TemporaryFolder()
    private val state = LocalState(ApplicationProvider.getApplicationContext<Context>())
    private val device = FakeDevice().apply { installed = mutableSetOf(Blocks.LOCALSEND) }
    private var boot = 1
    private fun blocks() = Blocks(device, state, { boot }, { listOf(Blocks.CHROME, "org.mozilla.firefox", "own") }, "own")

    @Test
    fun `the internet is everything but the school network`() {
        fun covered(address: String): Boolean {
            val bytes = InetAddress.getByName(address).address
            val value = bytes.fold(0L) { sum, byte -> sum * 256 + (byte.toInt() and 255) }
            return PublicRoutes.IPV4.any { route ->
                val start = InetAddress.getByName(route.address).address.fold(0L) { sum, byte -> sum * 256 + (byte.toInt() and 255) }
                value shr (32 - route.prefix) == start shr (32 - route.prefix)
            }
        }
        listOf("1.1.1.1", "8.8.8.8", "9.255.255.255", "11.0.0.0", "100.63.255.255", "100.128.0.0", "172.15.0.1", "172.32.0.0", "192.167.9.9", "192.169.0.0", "223.255.255.255")
            .forEach { assertTrue(it, covered(it)) }
        listOf("10.0.0.1", "10.255.255.255", "172.16.0.1", "172.31.255.255", "192.168.178.1", "169.254.1.1", "224.0.0.251", "255.255.255.255", "127.0.0.1", "100.64.0.1")
            .forEach { assertFalse(it, covered(it)) }
        assertTrue(PublicRoutes.IPV4.size < 100)
        fun covered6(address: String) = PublicRoutes.IPV6.any { route ->
            fun bits(text: String) = InetAddress.getByName(text).address.joinToString("") { (it.toInt() and 255).toString(2).padStart(8, '0') }.take(route.prefix)
            bits(address) == bits(route.address)
        }
        listOf("2606:4700::1111", "3fff::1", "64:ff9b::101:101", "64:ff9b:1::101:101").forEach { assertTrue(it, covered6(it)) }
        listOf("fe80::1", "fd00::1", "ff02::fb", "::1").forEach { assertFalse(it, covered6(it)) }
    }

    @Test
    fun `every switch works and can be lifted`() {
        val blocks = blocks()
        Block.entries.forEach { assertTrue(it.id, blocks.set(it, true, null)) }
        assertEquals(Block.entries.toSet(), blocks.active.value)
        assertTrue(device.internetBlocked)
        assertEquals(setOf(Blocks.LOCALSEND, "org.mozilla.firefox"), device.suspended)
        assertTrue(UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA in device.restrictions && UserManager.DISALLOW_USB_FILE_TRANSFER in device.restrictions)
        assertEquals(1, device.appPolicies.getValue(Blocks.CHROME)["IncognitoModeAvailability"])
        Block.entries.forEach { assertFalse(it.id, blocks.set(it, false, null)) }
        assertTrue(blocks.active.value.isEmpty() && device.suspended.isEmpty() && device.restrictions.isEmpty())
        assertFalse(device.internetBlocked)
        assertTrue(device.appPolicies.getValue(Blocks.CHROME).isEmpty())
    }

    @Test
    fun `the web filter hands its lists to Chrome`() {
        val settings = WebfilterSettings(WebfilterSettings.Mode.ALLOW, emptySet(), emptyList(), listOf("example.org"))
        assertTrue(blocks().set(Block.WEBFILTER, true, settings))
        val policy = device.appPolicies.getValue(Blocks.CHROME)
        assertEquals(listOf("*"), policy["URLBlocklist"])
        assertTrue(policy["URLAllowlist"].toString().contains("example.org"))
    }

    @Test
    fun `what Android refuses is not reported as in force`() {
        val blocks = blocks()
        device.notSuspendable += Blocks.LOCALSEND
        assertFalse(blocks.set(Block.LOCALSEND, true, null))
        device.broken += "internet_blocked"
        assertFalse(blocks.set(Block.INTERNET, true, null))
        device.notSuspendable += "org.mozilla.firefox"
        assertFalse(blocks.set(Block.WEBFILTER, true, null))
        assertTrue("and Chrome is free again", device.appPolicies.getValue(Blocks.CHROME).isEmpty())
        assertTrue(blocks.active.value.isEmpty())
    }

    @Test
    fun `blocks end with the restart of the tablet, not of the app`() {
        blocks().set(Block.STORAGE, true, null)
        blocks().run {
            restore()
            assertEquals(setOf(Block.STORAGE), active.value)
        }
        boot++
        blocks().run {
            restore()
            assertTrue(active.value.isEmpty())
        }
        assertFalse(UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA in device.restrictions)
    }

    @Test
    fun `the tablet keeps its key`() {
        val dir = folder.root.resolve("config")
        val key = ConfigStore(dir, testBox()).deviceKey()
        assertEquals(key.publicKeyLine, ConfigStore(dir, testBox()).deviceKey().publicKeyLine)
        dir.walk().filter { it.isFile }.forEach { file ->
            assertFalse(file.readBytes().toList().windowed(32).any { it == key.seed.toList() })
        }
    }

    @Test
    fun `jpeg there and back`() {
        val pixels = IntArray(64 * 32) { 0xFF2040A0.toInt() }
        val jpeg = AndroidJpeg.encode(pixels, 64, 32, 80)
        val back = AndroidJpeg.decode(jpeg, 64, 32)!!
        assertEquals(64 * 32, back.size)
        assertTrue(back.all { (it and 255) - 0xA0 in -8..8 && it ushr 24 == 255 })
        assertNull("another size than announced", AndroidJpeg.decode(jpeg, 32, 64))
        assertNull(AndroidJpeg.decode(ByteArray(20), 64, 32))
    }
}
