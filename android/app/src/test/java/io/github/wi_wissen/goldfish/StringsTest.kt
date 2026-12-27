package io.github.wi_wissen.goldfish

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class StringsTest {
    private fun strings(folder: String): Map<String, String> {
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val files = File("src/main/res/$folder").listFiles { file -> file.name.startsWith("strings") }!!
        return files.map { builder.parse(it).getElementsByTagName("string") }
            .flatMap { nodes -> (0 until nodes.length).map(nodes::item) }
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
