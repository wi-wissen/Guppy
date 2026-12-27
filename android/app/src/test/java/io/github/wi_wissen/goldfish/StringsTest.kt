package io.github.wi_wissen.goldfish

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class StringsTest {
    private fun strings(folder: String): Map<String, String> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/$folder/strings.xml")).getElementsByTagName("string")
        return (0 until nodes.length).map { nodes.item(it) }
            .filter { it.attributes.getNamedItem("translatable") == null }
            .associate { it.attributes.getNamedItem("name").nodeValue to it.textContent }
    }

    @Test
    fun `both languages have the same texts and places`() {
        val english = strings("values")
        val german = strings("values-de")
        assertEquals(english.keys, german.keys)
        val place = Regex("%\\d\\\$[sd]")
        english.forEach { (name, text) ->
            assertEquals(name, place.findAll(text).map { it.value }.toSet(), place.findAll(german.getValue(name)).map { it.value }.toSet())
        }
    }
}
