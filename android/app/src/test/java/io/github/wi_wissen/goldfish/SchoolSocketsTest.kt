package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.network.Way
import io.github.wi_wissen.goldfish.network.towards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetAddress

class SchoolSocketsTest {
    private fun way(name: String, address: String, prefix: Int, local: Boolean, preferred: Boolean) =
        Way(name, listOf(InetAddress.getByName(address) to prefix), local, preferred)

    private fun List<Way<String>>.to(address: String) = towards(InetAddress.getByName(address))

    private val mobile = way("mobile", "10.20.30.40", 30, local = false, preferred = true)
    private val school = way("wifi", "192.168.4.17", 22, local = true, preferred = false)

    @Test
    fun `the school lies in the Wi-Fi, also when Android prefers mobile data`() {
        val both = listOf(mobile, school)
        assertEquals("wifi", both.to("192.168.7.250"))
        assertEquals("another part of the school", "wifi", both.to("10.1.2.3"))
        assertEquals("wifi", both.to("fd00::1"))
    }

    @Test
    fun `the internet stays with Android`() {
        assertNull(listOf(mobile, school).to("203.0.113.5"))
        assertNull(listOf(mobile, school).to("2001:db8::5"))
        assertNull(emptyList<Way<String>>().to("192.168.4.1"))
        assertNull(listOf(mobile).to("192.168.4.1"))
    }

    @Test
    fun `nothing to choose while Android goes there by itself`() {
        assertNull(listOf(mobile, way("wifi", "192.168.4.17", 22, local = true, preferred = true)).to("192.168.4.1"))
    }

    @Test
    fun `the network beside the tablet comes before all others`() {
        val cable = way("cable", "172.16.0.9", 16, local = true, preferred = false)
        assertEquals("cable", listOf(mobile, school, cable).to("172.16.3.3"))
        assertEquals("wifi", listOf(mobile, cable, school).to("192.168.4.1"))
        // The emulator of the test: there the network without internet is the mobile one.
        val other = way("wifi", "10.0.2.16", 24, local = true, preferred = true)
        assertEquals("eth0", listOf(other, way("eth0", "192.168.77.60", 24, local = false, preferred = false)).to("192.168.77.1"))
    }
}
