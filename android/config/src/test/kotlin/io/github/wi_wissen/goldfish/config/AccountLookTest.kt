// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import org.junit.Assert.assertEquals
import org.junit.Test

class AccountLookTest {
    private fun parse(text: String) = AccountLook.parse(text.toByteArray(), setOf("beach"))
    private val empty = AccountLook()

    @Test
    fun readsAndWritesWhatGoldfishOsWrites() {
        val text = "{\n \"style\": \"dark\",\n \"accent\": \"teal\",\n \"wallpaper\": \"beach\",\n" +
            " \"mouse_speed\": -0.25,\n \"touchpad_speed\": 1.0,\n \"layout\": \"dock\"\n}\n"
        val look = AccountLook(Style.DARK, Accent.TEAL, "beach", -0.25, 1.0, DesktopLayout.DOCK)
        assertEquals(look, parse(text))
        assertEquals(text, look.toBytes().decodeToString())
        assertEquals("{}\n", empty.toBytes().decodeToString())
        assertEquals(empty, parse("{}"))
    }

    @Test
    fun leavesOutWhatIsNotValid() {
        assertEquals(
            AccountLook(accent = Accent.RED, mouseSpeed = 1.0, touchpadSpeed = 0.12),
            parse("""{"style": 1, "accent": "red", "wallpaper": "../beach", "mouse_speed": 7, "touchpad_speed": 0.125, "layout": ["dock"], "x": {}}"""),
        )
        assertEquals(AccountLook(wallpaper = "school"), parse("""{"wallpaper": "school", "style": "DARK", "mouse_speed": true, "touchpad_speed": 1e999}"""))
    }

    @Test
    fun aBrokenFileIsEmpty() {
        for (text in listOf("", "[]", "{", "\"dark\"", "\ufeff{\"style\":\"dark\"}", """{"style":"dark","style":"dark"}""",
            """{"style":"dark","mouse_speed":NaN}""", """{"style":"dark","a":{"b":1,"b":2}}""", "{\"style\":\"dark\"}" + " ".repeat(4096))) {
            assertEquals(text.take(40), empty, parse(text))
        }
        assertEquals(empty, AccountLook.parse(byteArrayOf(-61, 40), emptySet()))
    }
}
