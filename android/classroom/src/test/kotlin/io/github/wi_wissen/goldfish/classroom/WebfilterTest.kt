// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebfilterTest {
    private val typed = listOf(
        "example.org", "https://www.Example.org/a/?b#c", "*.example.org", "http://user:pw@example.org:8080/x y", "", " example.org ",
        "example.org/Straße/ü?x", "bücher.example/über uns", "bücher.example/über", "localhost", "192.168.1.1", "ftp://example.org",
        "javascript:alert(1)", "a.b", "exa mple.org", "example..org", "-x.org", "example.org.", "https://", "www.www.example.org",
        "xn--bcher-kva.example", "example.org/a%20b", "example.org/a;b=c,d", "EXAMPLE.ORG/PATH", "example.org#x", "example.org?x=/y", "ſ.example",
        "example.org/" + "a".repeat(400), "ex_ample.org", "example.123", "[::1]/x", "example.org/a+b",
    )

    @Test
    fun `entries become the same as in Goldfish OS`() {
        Goldfish.need()
        val peer = Goldfish.script("webfilter_peer.py").start()
        peer.outputStream.use { it.write(Json.write(typed).toByteArray()) }
        val expected = Json.parse(peer.inputStream.readBytes().decodeToString()) as List<*>
        assertEquals(typed.size, expected.size)
        for ((text, pair) in typed.zip(expected)) {
            val site = WebfilterSettings.site(text)
            assertEquals(text, pair, listOf(site, site?.let(WebfilterSettings::shown)))
        }
    }

    @Test
    fun `settings survive writing and reading, rubbish does not`() {
        val settings = WebfilterSettings(WebfilterSettings.Mode.ALLOW, emptySet(), listOf("x.example", "nonsense"), listOf("Example.org/", "example.org"))
        assertEquals(listOf("example.org"), settings.allow)
        assertEquals(settings, WebfilterSettings.parse(settings.toJson()))
        assertEquals("""{"mode":"block","categories":["ai","games"],"block":[],"allow":["wikipedia.org","klexikon.zum.de","schulki.de"]}""", WebfilterSettings.DEFAULT.toJson())
        for (bad in listOf("", "[]", "{}", """{"mode":"off"}""", """{"mode":1}""")) assertNull(WebfilterSettings.parse(bad))
        val odd = WebfilterSettings.parse("""{"mode":"block","categories":"ai","block":{"a":1},"allow":[1,null,"a.example"]}""")!!
        assertEquals("""{"mode":"block","categories":[],"block":[],"allow":["a.example"]}""", odd.toJson())
    }

    @Test
    fun `Chrome gets blocked or allowed websites`() {
        val own = List(200) { "site$it.example" }
        val block = ChromePolicy.of(WebfilterSettings(WebfilterSettings.Mode.BLOCK, WebfilterSettings.Category.entries.toSet(), own, listOf("a.example")))
        assertTrue(block.urlBlocklist.size in 900..1000)
        assertEquals(own, block.urlBlocklist.take(200))
        for (site in listOf("chatgpt.com", "github.com/copilot", ".duckduckgo.com")) assertTrue(site, site in block.urlBlocklist)
        assertTrue(CategoryLists.BUNDLED.games.all { it in block.urlBlocklist })
        assertEquals(emptyList<String>(), block.urlAllowlist)
        val allow = ChromePolicy.of(WebfilterSettings(WebfilterSettings.Mode.ALLOW, WebfilterSettings.Category.entries.toSet(), own, listOf("a.example")))
        assertEquals(listOf("*") to listOf("a.example"), allow.urlBlocklist to allow.urlAllowlist)
        assertEquals(emptyList<String>(), ChromePolicy.OFF.urlBlocklist)
    }

    @Test
    fun `newer lists are taken only when they are whole`() {
        val ai = CategoryLists.BUNDLED.ai.joinToString("\n")
        val games = CategoryLists.BUNDLED.games.joinToString("\n")
        assertNotNull(CategoryLists.parse("# list\n$ai\nnew.example\n", games))
        assertNull(CategoryLists.parse("chatgpt.com", games))
        assertNull(CategoryLists.parse("$ai\n<html>", games))
    }
}
