package io.github.wi_wissen.goldfish

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** On a tablet Guppy says "tablet", on a phone "device". Both must stay the same text. */
class WordsTest {
    private fun texts(folder: String): Map<String, String> = File("src/main/res/$folder").listFiles { file -> file.name.startsWith("strings") }!!
        .flatMap { file -> LINE.findAll(file.readText()).map { it.groupValues[1] to it.groupValues[2] } }.toMap()

    @Test
    fun `the texts of a tablet differ from the others only in that word`() {
        for (language in listOf("values", "values-de")) {
            val others = texts(language)
            assertEquals("a phone is no tablet", emptyList<String>(), others.filterValues { "tablet" in it.lowercase() }.keys.toList())
            val tablet = texts("$language-sw600dp")
            assertTrue(tablet.isNotEmpty())
            assertEquals(tablet.mapValues { (_, text) -> plain(text) }, tablet.mapValues { (name, _) -> others[name]?.let(::plain) })
        }
    }

    private fun plain(text: String): String = OTHER_WORDS.fold(text.lowercase()) { all, (from, to) -> all.replace(from, to) }

    private companion object {
        val LINE = Regex("<string name=\"(\\w+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
        val OTHER_WORDS = listOf(
            "tablet-ansicht" to "normale ansicht", "normalen ansicht" to "normale ansicht",
            "tablet view" to "normal view", "die tablets" to "die geräte", "tablets betreut" to "geräte betreut",
            "dieses tablets" to "dieses geräts", "tablet" to "",  "device" to "", "gerät" to "",
        )
    }
}
