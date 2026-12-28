package io.github.wi_wissen.goldfish.classroom

import kotlin.math.sqrt

/**
 * What the note "Fernansicht aktiv" looks like, to find it again in a picture of the screen. Android hides the windows
 * of apps above some of its own pages, for example a question for a permission, and tells nobody.
 *
 * Only light and dark are compared, not the colours themselves: Android 16 records them slightly shifted, and behind a
 * dialog the note is darker but still readable.
 */
class NoteMark(pixels: IntArray, private val width: Int, private val height: Int) {
    private class Point(val x: Int, val y: Int, val light: Double)

    // The corners are transparent and show what lies below.
    private val points = buildList {
        for (y in 1 until height - 1 step STEP) for (x in 1 until width - 1 step STEP) {
            if (around(x, y) { at -> pixels[at].ushr(24) == 0xFF }) add(Point(x, y, light(pixels, width, x, y)))
        }
    }

    private inline fun around(x: Int, y: Int, test: (Int) -> Boolean): Boolean {
        for (dy in -1..1) for (dx in -1..1) if (!test((y + dy) * width + x + dx)) return false
        return true
    }

    /** Is the note in [frame], with its upper left corner at [left], [top]? */
    fun isIn(frame: Frame, left: Int, top: Int): Boolean {
        if (points.isEmpty() || left < 0 || top < 0 || left + width > frame.width || top + height > frame.height) return false
        val seen = DoubleArray(points.size) { light(frame.pixels, frame.width, left + points[it].x, top + points[it].y) }
        val meanSeen = seen.average()
        val meanMark = points.sumOf { it.light } / points.size
        var both = 0.0
        var ofSeen = 0.0
        var ofMark = 0.0
        points.forEachIndexed { at, point ->
            val a = seen[at] - meanSeen
            val b = point.light - meanMark
            both += a * b
            ofSeen += a * a
            ofMark += b * b
        }
        if (ofSeen < points.size * FAINT * FAINT || ofMark == 0.0) return false // one colour, or next to nothing to read
        return both / sqrt(ofSeen * ofMark) >= ALIKE
    }

    private companion object {
        const val STEP = 2
        const val ALIKE = 0.8
        const val FAINT = 8.0

        /** The mean of nine points, so that a letter drawn half a point further is still the same. */
        fun light(pixels: IntArray, width: Int, x: Int, y: Int): Double {
            var sum = 0
            for (dy in -1..1) for (dx in -1..1) {
                val it = pixels[(y + dy) * width + x + dx]
                sum += (it ushr 16 and 0xFF) * 3 + (it ushr 8 and 0xFF) * 6 + (it and 0xFF)
            }
            return sum / 90.0
        }
    }
}
