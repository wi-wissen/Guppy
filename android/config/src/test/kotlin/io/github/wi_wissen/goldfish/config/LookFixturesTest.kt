// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** shared/look-fixtures: `.goldfish.json` and `.guppy.json` of a person. */
class LookFixturesTest {
    private class Case(val name: String, val file: String, val text: String, val look: Map<String, Any>)

    private val root = File(requireNotNull(System.getProperty("guppy.look.fixtures")), "looks.json")
        .let { JsonParser.parse(it.name, it.readBytes()) as Node.Obj }
    private val wallpapers = (root.entries.getValue("wallpapers") as Node.Obj).entries
        .mapValues { (_, ids) -> (ids as Node.Arr).items.map(::plain).toSet() }
    private val cases = (root.entries.getValue("cases") as Node.Arr).items.map { node ->
        val case = (node as Node.Obj).entries
        val look = (case.getValue("look") as Node.Obj).entries.mapValues { (_, value) -> plain(value) }
        Case(plain(case.getValue("name")) as String, plain(case.getValue("file")) as String, plain(case.getValue("text")) as String, look)
    }

    private fun plain(node: Node): Any = when (node) {
        is Node.Str -> node.value
        is Node.Num -> node.value
        is Node.Bool -> node.value
        else -> error("not expected in the fixtures")
    }

    private fun values(look: AccountLook) = listOfNotNull(
        look.style?.let { "style" to it.name.lowercase() },
        look.accent?.let { "accent" to it.name.lowercase() },
        look.wallpaper?.let { "wallpaper" to it },
        look.mouseSpeed?.let { "mouse_speed" to it },
        look.touchpadSpeed?.let { "touchpad_speed" to it },
        look.layout?.let { "layout" to it.name.lowercase() },
    ).toMap()

    private fun values(look: GuppyLook) = listOfNotNull(
        look.wallpaper?.let { "wallpaper" to it },
        when (val color = look.color) {
            null -> null
            LookColor.Picture -> "color" to "wallpaper"
            is LookColor.Seed -> "color" to "#%06x".format(color.rgb)
        },
        ("themed_icons" to true).takeIf { look.themedIcons },
    ).toMap()

    @Suppress("UNCHECKED_CAST")
    private fun known(file: String) = wallpapers.getValue(file) as Set<String>

    @Test
    fun everyCaseIsReadAsWritten() {
        assertTrue(cases.map { it.file }.toSet() == setOf(GuppyLook.FILE_NAME, AccountLook.FILE_NAME))
        for (case in cases) {
            val bytes = case.text.toByteArray()
            val found = when (case.file) {
                GuppyLook.FILE_NAME -> values(GuppyLook.parse(bytes, known(case.file)))
                else -> values(AccountLook.parse(bytes, known(case.file)))
            }
            assertEquals("${case.file}, ${case.name}", case.look, found)
        }
    }

    @Test
    fun whatIsWrittenIsReadAgain() {
        for (case in cases) {
            val bytes = case.text.toByteArray()
            if (case.file == GuppyLook.FILE_NAME) {
                val look = GuppyLook.parse(bytes, known(case.file))
                assertEquals(case.name, look, GuppyLook.parse(look.toBytes(), known(case.file)))
            } else {
                val look = AccountLook.parse(bytes, known(case.file))
                assertEquals(case.name, look, AccountLook.parse(look.toBytes(), known(case.file)))
            }
        }
        val first = cases.first()
        assertEquals(first.text, GuppyLook.parse(first.text.toByteArray(), known(first.file)).toBytes().decodeToString())
    }

    @Test
    fun bytesThatAreNoTextAreEmpty() {
        assertEquals(GuppyLook(), GuppyLook.parse(byteArrayOf(-61, 40), emptySet()))
        assertEquals(GuppyLook(), GuppyLook.parse(byteArrayOf(-17, -69, -65) + """{"version": 1, "color": "#000000"}""".toByteArray(), emptySet()))
    }

    @Test
    fun writingKeepsAPictureOfANewerGoldfishOs() {
        val text = """{"accent": "teal", "wallpaper": "northern-lights"}""".toByteArray()
        assertEquals(null, AccountLook.parse(text, setOf("beach")).wallpaper)
        assertEquals("northern-lights", AccountLook.parse(text, null).wallpaper)
        assertEquals(null, AccountLook.parse("""{"wallpaper": "../x"}""".toByteArray(), null).wallpaper)
    }
}
