package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.ui.TypedText
import org.junit.Assert.assertEquals
import org.junit.Test

class TypedTextTest {
    private val typed = TypedText()
    private val rest = TypedText.REST

    private fun send(vararg texts: String) = texts.flatMap(typed::changedTo).joinToString("")

    @Test
    fun `fast letters arrive once`() {
        assertEquals("gold", send(rest + "g", rest + "go", rest + "gol", rest + "gold"))
    }

    @Test
    fun `backspace, enter and a corrected letter`() {
        assertEquals("ab\b", send(rest + "a", rest + "ab", rest + "a"))
        assertEquals("\nx", send(rest + "a\n", rest + "a\nx"))
        assertEquals("\b\bc", send(rest + "a", rest + "ac"))
    }

    @Test
    fun `backspace without a letter before`() {
        assertEquals("\b\b", send(rest.dropLast(1), rest.dropLast(2)))
    }

    @Test
    fun `a letter that still belongs to the text before the field was emptied`() {
        assertEquals("gold", send(rest + "gold"))
        typed.startOver()
        assertEquals("f", send(rest + "goldf"))
        assertEquals("i", send(rest + "goldfi"))
        typed.startOver()
        assertEquals("\b", send(rest + "goldf"))
        typed.startOver()
        assertEquals("x", send(rest + "x"))
        assertEquals("y", send(rest + "xy"))
    }

    @Test
    fun `the same word once more`() {
        repeat(3) {
            assertEquals("xy", send(rest + "x", rest + "xy"))
            typed.startOver()
        }
        assertEquals("x", send(rest + "x"))
        typed.startOver()
        assertEquals("x", send(rest + "x"))
    }
}
