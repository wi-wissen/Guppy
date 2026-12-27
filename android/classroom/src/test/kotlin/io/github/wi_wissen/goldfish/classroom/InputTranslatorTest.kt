// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.classroom.RemoteInput.Key
import io.github.wi_wissen.goldfish.classroom.RemoteInput.LongPress
import io.github.wi_wissen.goldfish.classroom.RemoteInput.Press
import io.github.wi_wissen.goldfish.classroom.RemoteInput.Scroll
import io.github.wi_wissen.goldfish.classroom.RemoteInput.Swipe
import io.github.wi_wissen.goldfish.classroom.RemoteInput.Tap
import io.github.wi_wissen.goldfish.classroom.RemoteInput.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InputTranslatorTest {
    private var now = 0L
    private val events = ArrayList<RemoteInput>()
    private val input = InputTranslator({ now }) { events += it }

    private fun type(vararg keysyms: Int) = keysyms.forEach { input.key(true, it, null); input.key(false, it, null) }
    private fun got(vararg expected: RemoteInput) { assertEquals(expected.toList(), events.toList()); events.clear() }

    @Test
    fun `clicks, long presses, swipes and the wheel`() {
        input.pointer(1, 10, 20); now += 80; input.pointer(0, 12, 21)
        got(Press(10, 20), Tap(10, 20))
        input.pointer(1, 10, 20); now += 700; input.pointer(0, 10, 20)
        got(Press(10, 20), LongPress(10, 20))
        input.pointer(4, 5, 6); input.pointer(0, 5, 6)
        got(LongPress(5, 6))
        input.pointer(1, 0, 0); now += 50; input.pointer(1, 50, 0); now += 50; input.pointer(0, 100, 0)
        got(Press(0, 0), Swipe(listOf(Swipe.Point(0, 0, 0), Swipe.Point(50, 0, 50), Swipe.Point(100, 0, 100))))
        input.pointer(16, 7, 8); input.pointer(0, 7, 8); input.pointer(8, 7, 8); input.pointer(0, 7, 8)
        got(Scroll(7, 8, 0, 1), Scroll(7, 8, 0, -1))
        input.pointer(1, 0, 0)
        repeat(10_000) { now++; input.pointer(1, it % 900, it % 700) }
        input.pointer(0, 33, 44)
        val swipe = events.filterNot { it is Press }.single() as Swipe
        assertTrue(swipe.points.size <= 201 && swipe.points.last() == Swipe.Point(33, 44, 10_000))
        assertTrue(swipe.points.zipWithNext().all { (a, b) -> a.atMs <= b.atMs })
    }

    @Test
    fun `text with umlauts, dead keys and old keysyms`() {
        type('a'.code, 'Ä'.code, 0x20ac, 0x01000000 + 0x1f600, 0x1b9, 0x6c1, 0xffb5)
        got(Text("a"), Text("Ä"), Text("€"), Text("😀"), Text("š"), Text("а"), Text("5"))
        type(0xfe51, 'e'.code, 0xfe52, ' '.code, 0xfe51, 'x'.code)
        got(Text("é"), Text("^"), Text("´x"))
        type(0x0100d800, 0, -1, 0x7f, 0x01000007)
        got()
    }

    @Test
    fun `special keys and shortcuts`() {
        type(0xff1b, 0xffeb)
        got(Key(SpecialKey.BACK), Key(SpecialKey.HOME))
        input.key(true, 0xffe3, null); type('c'.code, 'V'.code, 'q'.code); input.key(false, 0xffe3, null)
        got(Key(SpecialKey.COPY, ctrl = true), Key(SpecialKey.PASTE, ctrl = true))
        input.key(true, 0xffe9, null); type(0xff09, 'f'.code); input.key(false, 0xffe9, null)
        got(Key(SpecialKey.RECENTS))
        input.key(true, 0xffe1, null); type(0xff51); input.key(false, 0xffe1, null)
        got(Key(SpecialKey.LEFT, shift = true))
        input.key(true, 0xffeb, null); type('l'.code); input.key(false, 0xffeb, null)
        got()
    }

    @Test
    fun `after a reset nothing half comes`() {
        input.pointer(1, 1, 1)
        input.key(true, 0xffe3, null)
        input.reset()
        input.pointer(0, 300, 300)
        type('a'.code)
        got(Press(1, 1), Text("a")) // Press carries nothing out
    }
}
