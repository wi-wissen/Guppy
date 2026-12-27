// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** shared/home-fixtures: what a tablet hands to the editor of the website. */
class ArrangementTest {
    private val cases = File(requireNotNull(System.getProperty("guppy.home.fixtures")), "arrangements.json")
        .let { (JsonParser.parse(it.name, it.readBytes()) as Node.Obj).entries.getValue("cases") as Node.Arr }.items.map { (it as Node.Obj).entries }

    private fun text(node: Node?) = (node as Node.Str).value
    private fun texts(node: Node?) = (node as Node.Arr).items.map(::text)
    private fun names(node: Node?) = (node as Node.Obj).entries.mapValues { (_, name) -> text(name) }
    private fun entries(node: Node?) = (node as Node.Arr).items.map {
        if (it is Node.Obj) HomeEntry.Folder(text(it.entries["folder"]), texts(it.entries["items"])) else HomeEntry.Item(text(it))
    }
    private fun layout(node: Node?) = (node as? Node.Obj)?.entries?.let { home ->
        val allApps = (home["all_apps"] as Node.Bool).value
        val pages = home["pages"] as Node.Arr?
        if (pages == null) HomeLayout(texts(home["dock"]), entries(home["grid"]), allApps)
        else HomeLayout(texts(home["dock"]), pages.items.map(::entries), allApps, hasPages = true)
    }

    private fun read(json: String) =
        (GoldfishConfig.parse(ConfigFile.ANDROID, "{\"version\": 1, \"home\": $json}".toByteArray()).getOrNull() as AndroidConfig).home

    @Test
    fun aTabletWritesWhatStandsInTheFixtures() {
        assertTrue(cases.size > 2)
        for (case in cases) {
            val written = Arrangement(layout(case["home"]), names(case["names"]), texts(case["not_installed"])).toBytes().decodeToString()
            assertEquals(text(case["name"]), text(case["text"]), written)
            val read = (JsonParser.parse(Arrangement.FILE_NAME, written.toByteArray(), strict = true) as Node.Obj).entries
            assertEquals(layout(case["home"]), layout(read["home"]))
            assertEquals(names(case["said"]), read["names"]?.let(::names).orEmpty())
            assertEquals(texts(case["missing"]), read["not_installed"]?.let(::texts).orEmpty())
        }
    }

    @Test
    fun aLayoutIsReadAsItWasWritten() {
        for (home in cases.mapNotNull { layout(it["home"]) } + HomeLayout()) assertEquals(home, read(home.toJson()))
    }

    @Test
    fun theFingerprintIsThatOfTheContent() {
        val print = read("""{"dock": ["a.b"], "grid": ["c.d", "e.f"]}""")!!.fingerprint
        assertEquals(print, read("""{ "all_apps": true, "grid": ["c.d","e.f"],
            "dock": ["a.b"] }""")!!.fingerprint)
        for (other in listOf("""{"dock": ["a.b"], "grid": ["e.f", "c.d"]}""", """{"dock": ["a.b"], "grid": [{"folder": "x", "items": ["c.d", "e.f"]}]}""", """{"dock": ["a.b"], "grid": ["c.d", "e.f"], "all_apps": false}""")) {
            assertNotEquals(print, read(other)!!.fingerprint)
        }
    }

    @Test
    fun namesNeverMakeTheFileTooLarge() {
        val apps = List(200) { at -> HomeEntry.Folder("f$at", List(18) { "org.example.a$at.b$it" + "x".repeat(20) }) }
        val home = HomeLayout(grid = apps)
        val bytes = Arrangement(home, home.items.associateWith { "ü".repeat(60) }).toBytes()
        assertTrue(bytes.size <= GoldfishConfig.MAX_JSON_BYTES)
        assertTrue("\"names\"" !in bytes.decodeToString())
    }

    @Test
    fun aLongNameIsNotCutThroughASign() {
        val text = Arrangement(HomeLayout(listOf("a.b")), mapOf("a.b" to "x".repeat(59) + "\ud83d\ude00")).toBytes().decodeToString()
        assertTrue(text, "\"a.b\": \"${"x".repeat(59)}\"" in text)
    }
}
