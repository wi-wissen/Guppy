// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestrictionTest {
    @Test
    fun `names have 40 visible characters`() {
        assertEquals("Klassenarbeit", visibleName(" Klassen\u202Earbeit\n"))
        assertEquals("a b", visibleName("a\u00A0 b\u200B"))
        assertEquals("\uD83D\uDE00".repeat(40), visibleName("\uD83D\uDE00".repeat(50)))
        assertEquals("ab", visibleName("a\uD83Db"))
        assertEquals("", visibleName(5))
    }

    @Test
    fun `only addresses of websites`() {
        val good = listOf("https://anton.app/a?b=1", "HTTP://r204.example:8080", "https://\u00FCben.example")
        val bad = listOf(
            "https://a:b@evil.example/", "file:///sdcard/x", "javascript:alert(1)", "intent://x#Intent;end", "https://", "https://a.example/ x",
            "https://a.example\\@b", "https://a.example/\n", "https://a.example/\u202Ex", "https://a.example/" + "x".repeat(300), 5, null,
        )
        assertEquals(good, cleanAddresses(good + good + bad))
        assertEquals(40, cleanAddresses(List(999) { "https://a.example/$it" }).size)
    }

    @Test
    fun `offers from the network`() {
        for (value in listOf(null, 5, "x", emptyList<Any>(), mapOf("home" to "yes", "sets" to 5, "pages" to mapOf("a" to 1)))) assertEquals(KioskOffers(), KioskOffers.read(value))
        assertEquals(KIOSK_OFFERS, KioskOffers.read(KIOSK_OFFERS.toMap()))
        val much = KioskOffers.read(mapOf("sets" to List(999) { "s$it" } + "s1", "pages" to List(999) { mapOf("address" to "https://a.example/$it") }))
        assertEquals(100 to 40, much.sets.size to much.pages.size)
        assertEquals(KioskPage("https://a.example/0", "https://a.example/0"), much.pages.first())
    }

    @Test
    fun `icons are plain pixels of one size`() {
        val bytes = iconBytes(ICON)!!
        assertEquals(listOf<Byte>(3, 5, 7, 1), bytes.slice(4..7)) // red, green, blue, opacity of 0x01030507
        assertArrayEquals(ICON, iconPixels(bytes))
        for (bad in listOf(null, ByteArray(0), bytes.copyOf(bytes.size - 1), bytes + 0)) assertNull(iconPixels(bad))
        assertNull(iconBytes(IntArray(5)))
    }

    @Test
    fun `nothing but an empty command is the end`() {
        assertTrue(readWish(mapOf("packages" to emptyList<Any>()))!!.isEmpty)
        assertTrue(readWish(emptyMap())!!.isEmpty)
        assertNull(readWish(mapOf("packages" to listOf("../x"))))
        assertNull(readWish(mapOf("set" to "\u200B")))
        assertNull(Restriction(set = "Klassenarbeit").within(KIOSK_APPS, KioskOffers()))
        assertNull(Restriction(home = true).within(KIOSK_APPS, KioskOffers()))
        assertFalse(Restriction(addresses = listOf("https://a.example")).isEmpty)
        assertEquals(Restriction.NONE, Restriction.NONE.within(emptyList(), KioskOffers()))
    }

    @Test
    fun `everything at its longest fits into one message`() {
        for (letter in listOf('x', '\u00E4')) {
            val name = { count: Int -> "$count".padEnd(40, letter) }
            val apps = List(60) { KioskApp("${"a".repeat(40)}.b$it", name(it)) }
            val pages = List(40) { KioskPage("https://$it.example/".padEnd(300, 'x'), name(it)) }
            val offers = KioskOffers(true, List(100) { name(it) }, pages).clean().fitting(apps)
            assertTrue("${offers.sets.size} sets, ${offers.pages.size} websites", offers.sets.size >= 20 && offers.pages.size >= 10)
            val header = mapOf(
                "type" to "state", "kiosk" to apps.map { it.packageName }, "kiosk_addresses" to offers.pages.map { it.address }, "kiosk_set" to name(1),
                "kiosk_apps" to apps.map { mapOf("package" to it.packageName, "name" to it.label) }, "kiosk_offers" to offers.toMap(),
            )
            val size = Message(header).encode().size
            assertTrue("$size bytes", size < 60 * 1024)
        }
        // What a school really has stays whole.
        val real = KioskOffers(true, List(100) { "Klassenarbeit f\u00FCr Klasse $it" }, List(20) { KioskPage("https://www.example.org/kurs/$it", "\u00DCbungen $it") })
        assertEquals(real, real.clean().fitting(List(60) { KioskApp("org.example.app$it", "Sch\u00F6ne App $it") }))
    }
}
