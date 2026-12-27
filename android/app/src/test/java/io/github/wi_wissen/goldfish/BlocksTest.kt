package io.github.wi_wissen.goldfish

import android.content.Context
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.classroom.AndroidJpeg
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.Blocks
import io.github.wi_wissen.goldfish.classroom.InternetProbe
import io.github.wi_wissen.goldfish.classroom.PublicRoutes
import io.github.wi_wissen.goldfish.classroom.WebfilterSettings
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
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
    private fun blocks() = Blocks(device, state, { boot }, { listOf(Blocks.CHROME, "org.mozilla.firefox", "own") }, "own", scope)
    private val scope = CoroutineScope(Dispatchers.Default)

    @After fun stop() = scope.cancel()

    private fun until(what: String, condition: () -> Boolean) {
        repeat(500) { if (condition()) return else Thread.sleep(10) }
        assertTrue(what, condition())
    }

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
        assertTrue(device.appPolicies.getValue(Blocks.CHROME).isEmpty() && device.appPolicies.getValue("own").isEmpty())
    }

    @Test
    fun `the web filter hands its lists to Chrome`() {
        val settings = WebfilterSettings(WebfilterSettings.Mode.ALLOW, emptySet(), emptyList(), listOf("example.org"))
        assertTrue(blocks().set(Block.WEBFILTER, true, settings))
        val policy = device.appPolicies.getValue(Blocks.CHROME)
        assertEquals(listOf("*"), policy["URLBlocklist"])
        assertTrue(policy["URLAllowlist"].toString().contains("example.org"))
        assertEquals("a Chrome before 86 knows only the old names", policy["URLBlocklist"], policy["URLBlacklist"])
        assertEquals(policy["URLAllowlist"], policy["URLWhitelist"])
        val windows = device.appPolicies.getValue("own")
        assertEquals("the windows of websites follow the same lists", policy["URLBlocklist"], windows["com.android.browser:URLBlocklist"])
        assertEquals(policy["URLAllowlist"], windows["com.android.browser:URLAllowlist"])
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
    fun `a stick that is already in is not claimed to be blocked`() {
        device.removableStorage = true
        assertFalse(blocks().set(Block.STORAGE, true, null))
        assertTrue("no other one can come", UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA in device.restrictions)
        val blocks = blocks()
        blocks.restore()
        assertFalse("nor after a crash of the app", Block.STORAGE in blocks.active.value)
        device.removableStorage = false
        assertTrue("pulled out", Block.STORAGE in blocks.active.value)

        device.removableStorage = true
        blocks.set(Block.STORAGE, false, null)
        device.removableStorage = false
        assertFalse("lifted stays lifted", Block.STORAGE in blocks.active.value)
        assertFalse(UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA in device.restrictions)
    }

    @Test
    fun `an internet block that falls away is not claimed and comes back`() {
        val blocks = blocks()
        assertTrue(blocks.set(Block.INTERNET, true, null))
        Thread.sleep(300) // the guard has looked once and pauses
        device.blockFails = true
        device.loseInternetBlock()
        assertFalse("at once", Block.INTERNET in blocks.active.value)
        device.blockFails = false
        until("set again") { Block.INTERNET in blocks.active.value && device.internetBlocked }
        assertFalse(blocks.set(Block.INTERNET, false, null))
        device.loseInternetBlock()
        Thread.sleep(800)
        assertFalse("lifted stays lifted", device.internetBlocked)
    }

    @Test
    fun `a block that never takes effect is undone`() {
        device.blockFails = true
        val blocks = blocks()
        assertFalse(blocks.set(Block.INTERNET, true, null))
        assertEquals("set and undone", 2, device.calls.count { it == "internet_blocked" })
        assertTrue(blocks.active.value.isEmpty())
    }

    @Test
    fun `after a crash of the app the internet block is proven before it is claimed`() {
        blocks().set(Block.INTERNET, true, null)
        device.blockFails = true
        device.internetBlocked = false // it went down with the app
        val next = blocks()
        next.restore()
        assertFalse(Block.INTERNET in next.active.value)
        device.blockFails = false
        until("proven") { Block.INTERNET in next.active.value }
    }

    @Test
    fun `the tunnel answers a probe and nothing else`() {
        val nonce = ByteArray(16) { it.toByte() }
        fun packet(to: Int = 1, port: Int = 9, protocol: Int = 17, data: ByteArray = nonce) = java.nio.ByteBuffer.allocate(28 + data.size)
            .put(0x45).put(0).putShort((28 + data.size).toShort()).putInt(0).put(64).put(protocol.toByte()).putShort(0)
            .put(byteArrayOf(192.toByte(), 0, 2, 1)).put(byteArrayOf(198.toByte(), 51, 100, to.toByte()))
            .putShort(40_000.toShort()).putShort(port.toShort()).putShort((8 + data.size).toShort()).putShort(0).put(data).array()
        val answer = InternetProbe.answer(packet().copyOf(2_000), 44)!!
        assertEquals(44, answer.size)
        assertEquals("198.51.100.1 to 192.0.2.1", listOf(198, 51, 100, 1, 192, 0, 2, 1), answer.slice(12..19).map { it.toInt() and 255 })
        assertEquals("back to the port it came from", listOf(0, 9, 0x9c, 0x40), answer.slice(20..23).map { it.toInt() and 255 })
        assertEquals(nonce.map { it.toInt() xor 0x5a }, answer.drop(28).map { it.toInt() })
        var sum = 0
        for (at in 0 until 20 step 2) sum += (answer[at].toInt() and 255 shl 8) + (answer[at + 1].toInt() and 255)
        assertEquals("checksum of the header", 0xffff, (sum and 0xffff) + (sum ushr 16))
        listOf(packet(to = 2), packet(port = 53), packet(protocol = 6), packet(data = ByteArray(15)), ByteArray(10), ByteArray(44) { 0x60 })
            .forEach { assertNull(InternetProbe.answer(it, it.size)) }
    }

    @Test
    fun `only packets in a row prove the block`() {
        val results = ArrayDeque(listOf(true, true, true, true, false, true, true, true, true, true))
        assertTrue(InternetProbe.await(5_000) { results.removeFirst() })
        assertTrue(results.isEmpty())
        assertFalse(InternetProbe.await(300) { false })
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
