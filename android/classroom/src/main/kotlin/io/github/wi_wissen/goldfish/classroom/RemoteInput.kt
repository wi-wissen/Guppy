// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import java.nio.charset.Charset
import java.text.Normalizer
import kotlin.math.abs

/** What a teacher does who controls the tablet. Coordinates: pixels of the frame offered last. */
public sealed interface RemoteInput {
    /** The left button went down: nothing to carry out yet, but time to look what is there. What it becomes follows. */
    public data class Press(val x: Int, val y: Int) : RemoteInput
    public data class Tap(val x: Int, val y: Int) : RemoteInput

    /** Long press; also the right button. */
    public data class LongPress(val x: Int, val y: Int) : RemoteInput

    /** A finished swipe: at least two points with their time in ms since the first. */
    public data class Swipe(val points: List<Point>) : RemoteInput {
        public data class Point(val x: Int, val y: Int, val atMs: Long)
    }

    /** Steps of the wheel, down and right positive. */
    public data class Scroll(val x: Int, val y: Int, val dx: Int, val dy: Int) : RemoteInput

    /** To insert at the cursor. */
    public data class Text(val text: String) : RemoteInput

    public data class Key(val key: SpecialKey, val ctrl: Boolean = false, val alt: Boolean = false, val shift: Boolean = false) : RemoteInput
}

/** Esc is [BACK], the Windows key [HOME], Alt+Tab [RECENTS]. */
public enum class SpecialKey {
    BACK, HOME, RECENTS, ENTER, BACKSPACE, DELETE, TAB, LEFT, RIGHT, UP, DOWN, PAGE_UP, PAGE_DOWN, LINE_START, LINE_END,
    SELECT_ALL, COPY, CUT, PASTE, UNDO,
}

/** X11 keysyms (keysymdef.h). */
internal object Keysyms {
    val SPECIAL = mapOf(
        0xff08 to SpecialKey.BACKSPACE, 0xff09 to SpecialKey.TAB, 0xfe20 to SpecialKey.TAB, 0xff0d to SpecialKey.ENTER,
        0xff8d to SpecialKey.ENTER, 0xff1b to SpecialKey.BACK, 0xffff to SpecialKey.DELETE, 0xff50 to SpecialKey.LINE_START,
        0xff51 to SpecialKey.LEFT, 0xff52 to SpecialKey.UP, 0xff53 to SpecialKey.RIGHT, 0xff54 to SpecialKey.DOWN,
        0xff55 to SpecialKey.PAGE_UP, 0xff56 to SpecialKey.PAGE_DOWN, 0xff57 to SpecialKey.LINE_END,
        0xff95 to SpecialKey.LINE_START, 0xff96 to SpecialKey.LEFT, 0xff97 to SpecialKey.UP, 0xff98 to SpecialKey.RIGHT,
        0xff99 to SpecialKey.DOWN, 0xff9a to SpecialKey.PAGE_UP, 0xff9b to SpecialKey.PAGE_DOWN, 0xff9c to SpecialKey.LINE_END,
        0xff9f to SpecialKey.DELETE, 0x1008ff26 to SpecialKey.BACK,
    )
    val SHORTCUTS = mapOf(
        'a' to SpecialKey.SELECT_ALL, 'c' to SpecialKey.COPY, 'x' to SpecialKey.CUT, 'v' to SpecialKey.PASTE, 'z' to SpecialKey.UNDO,
    )
    val SHIFT = setOf(0xffe1, 0xffe2)
    val CONTROL = setOf(0xffe3, 0xffe4)
    val ALT = setOf(0xffe9, 0xffea, 0xffe7, 0xffe8)
    val SUPER = setOf(0xffeb, 0xffec)
    private val NAMED = mapOf(
        0x20ac to '€', 0xaa9 to '—', 0xaaa to '–', 0xaae to '…', 0xad0 to '‘', 0xad1 to '’', 0xad2 to '“', 0xad3 to '”',
        0xafd to '‚', 0xafe to '„', 0xae6 to '•', 0xffaa to '*', 0xffab to '+', 0xffac to ',', 0xffad to '-', 0xffae to '.',
        0xffaf to '/', 0xffbd to '=', 0xff80 to ' ',
    )

    /** Dead keys: the combining character, and what the key gives before a space. */
    val DEAD = mapOf(
        0xfe50 to ('\u0300' to '`'), 0xfe51 to ('\u0301' to '´'), 0xfe52 to ('\u0302' to '^'), 0xfe53 to ('\u0303' to '~'),
        0xfe54 to ('\u0304' to '¯'), 0xfe55 to ('\u0306' to '˘'), 0xfe56 to ('\u0307' to '˙'), 0xfe57 to ('\u0308' to '¨'),
        0xfe58 to ('\u030a' to '°'), 0xfe59 to ('\u030b' to '˝'), 0xfe5a to ('\u030c' to 'ˇ'), 0xfe5b to ('\u0327' to '¸'),
        0xfe5c to ('\u0328' to '˛'),
    )

    /** The character a key types, or null. */
    fun text(keysym: Int): String? = when (keysym) {
        in 0x20..0x7e, in 0xa0..0xff -> keysym.toChar().toString()
        in 0x01000020..0x0110ffff -> (keysym - 0x01000000).takeIf { it >= 0xa0 || it in 0x20..0x7e }
            ?.takeIf { it !in 0xd800..0xdfff }?.let { String(Character.toChars(it)) }
        in 0xffb0..0xffb9 -> ('0' + (keysym - 0xffb0)).toString()
        else -> NAMED[keysym]?.toString() ?: old(keysym)
    }

    /** The keysyms before Unicode: the upper byte names the character set. */
    private fun old(keysym: Int): String? {
        val charset = when (keysym ushr 8) {
            1 -> "ISO-8859-2"
            2 -> "ISO-8859-3"
            3 -> "ISO-8859-4"
            6 -> "KOI8-R"
            else -> return null
        }
        if (keysym and 0xff < 0xa0) return null
        return String(byteArrayOf(keysym.toByte()), Charset.forName(charset)).takeIf { it != "\ufffd" }
    }

    /** The keysym that types [codePoint]. */
    fun of(codePoint: Int): Int = if (codePoint in 0x20..0x7e || codePoint in 0xa0..0xff) codePoint else 0x01000000 + codePoint
}

/** Makes gestures and text for Android out of the mouse and the keyboard of a large view. */
internal class InputTranslator(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val emit: (RemoteInput) -> Unit,
) : RfbInput {
    private var mask = 0
    private var start = 0L
    private var slop = 0
    private val points = ArrayList<RemoteInput.Swipe.Point>()
    private val held = HashSet<Int>()
    private var alone = 0                        // the Windows key while nothing else was pressed
    private var dead: Pair<Char, Char>? = null

    /** The input ended in the middle: nothing half comes later. */
    fun reset() {
        mask = 0
        points.clear()
        held.clear()
        dead = null
    }

    override fun pointer(mask: Int, x: Int, y: Int) {
        val pressed = mask and this.mask.inv()
        val released = this.mask and mask.inv()
        this.mask = mask
        val now = clock()
        if (pressed and LEFT != 0) {
            start = now
            slop = 0
            points.clear()
            points += RemoteInput.Swipe.Point(x, y, 0)
            emit(RemoteInput.Press(x, y))
        } else if (points.isNotEmpty()) {
            val first = points[0]
            slop = maxOf(slop, abs(x - first.x), abs(y - first.y))
            val last = points.last()
            // The end counts; on the way every second point goes when there are too many.
            if (last.x != x || last.y != y || released and LEFT != 0) points += RemoteInput.Swipe.Point(x, y, now - start)
            if (points.size > MAX_POINTS) thin()
        }
        if (released and LEFT != 0 && points.isNotEmpty()) {
            val first = points[0]
            when {
                slop > SLOP -> emit(RemoteInput.Swipe(points.toList()))
                now - start >= LONG_PRESS -> emit(RemoteInput.LongPress(first.x, first.y))
                else -> emit(RemoteInput.Tap(first.x, first.y))
            }
            points.clear()
        }
        if (pressed and RIGHT != 0) emit(RemoteInput.LongPress(x, y))
        for ((bit, dx, dy) in WHEEL) if (pressed and bit != 0) emit(RemoteInput.Scroll(x, y, dx, dy))
    }

    private fun thin() {
        val kept = points.filterIndexed { index, _ -> index % 2 == 0 || index == points.size - 1 }
        points.clear()
        points += kept
    }

    override fun key(down: Boolean, keysym: Int, xt: Int?) {
        if (!down) {
            held -= keysym
            if (keysym in Keysyms.SUPER && alone == keysym) emit(RemoteInput.Key(SpecialKey.HOME))
            alone = 0
            return
        }
        if (keysym in MODIFIERS) {
            held += keysym
            alone = if (keysym in Keysyms.SUPER) keysym else 0
            return
        }
        alone = 0
        val ctrl = held.any { it in Keysyms.CONTROL }
        val alt = held.any { it in Keysyms.ALT }
        val shift = held.any { it in Keysyms.SHIFT }
        val special = Keysyms.SPECIAL[keysym]
        val text = Keysyms.text(keysym)
        when {
            held.any { it in Keysyms.SUPER } -> Unit
            special != null -> {
                dead = null
                if (alt) {
                    when (special) {
                        SpecialKey.TAB -> emit(RemoteInput.Key(SpecialKey.RECENTS))
                        SpecialKey.LEFT -> emit(RemoteInput.Key(SpecialKey.BACK))
                        else -> Unit
                    }
                } else {
                    emit(RemoteInput.Key(special, ctrl, false, shift || keysym == ISO_LEFT_TAB))
                }
            }
            ctrl -> text?.singleOrNull()?.lowercaseChar()?.let(Keysyms.SHORTCUTS::get)?.let { emit(RemoteInput.Key(it, ctrl = true)) }
            alt -> Unit
            keysym in Keysyms.DEAD -> dead = Keysyms.DEAD[keysym]
            text != null -> emit(RemoteInput.Text(composed(text)))
        }
    }

    private fun composed(text: String): String {
        val (mark, plain) = dead ?: return text
        dead = null
        if (text == " ") return plain.toString()
        val one = Normalizer.normalize(text + mark, Normalizer.Form.NFC)
        return if (one.codePointCount(0, one.length) == 1) one else plain + text
    }

    private companion object {
        const val LEFT = 1
        const val RIGHT = 4
        val WHEEL = listOf(Triple(8, 0, -1), Triple(16, 0, 1), Triple(32, -1, 0), Triple(64, 1, 0))
        const val SLOP = 12
        const val LONG_PRESS = 500
        const val MAX_POINTS = 200
        const val ISO_LEFT_TAB = 0xfe20
        val MODIFIERS = Keysyms.SHIFT + Keysyms.CONTROL + Keysyms.ALT + Keysyms.SUPER + 0xfe03 + 0xff7e + 0xffe5 + 0xff7f
    }
}
