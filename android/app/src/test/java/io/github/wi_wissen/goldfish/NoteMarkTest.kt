package io.github.wi_wissen.goldfish

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.classroom.Frame
import io.github.wi_wissen.goldfish.classroom.NoteMark
import io.github.wi_wissen.goldfish.classroom.TextPicture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** Is "Fernansicht aktiv" to be seen in a picture of the screen? */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NoteMarkTest {
    private fun note(canvas: Canvas, x: Float, y: Float, back: Int = 0xFF1B2B4B.toInt(), ink: Int = Color.WHITE, text: String = "Fernansicht aktiv") {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = back }
        canvas.drawRoundRect(x, y, x + W, y + H, H / 2f, H / 2f, paint)
        canvas.drawText(text, x + 50, y + 38, paint.apply { color = ink; textSize = 26f })
    }

    private fun screen(back: Int, draw: (Canvas) -> Unit = {}): Frame {
        val bitmap = Bitmap.createBitmap(1280, 800, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(back)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (back == Color.WHITE) Color.BLACK else Color.WHITE; textSize = 26f }
        for (line in 1..25) canvas.drawText("A page of an app with much text on it, from one side to the other, line $line", 60f, line * 31f, paint)
        draw(canvas)
        return Frame(IntArray(1280 * 800).also { bitmap.getPixels(it, 0, 1280, 0, 0, 1280, 800) }, 1280, 800)
    }

    private val mark = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).let { bitmap ->
        note(Canvas(bitmap), 0f, 0f)
        NoteMark(IntArray(W * H).also { bitmap.getPixels(it, 0, W, 0, 0, W, H) }, W, H)
    }

    private fun Frame.changed(change: (Int) -> Int) =
        Frame(IntArray(pixels.size) { at -> pixels[at].let { Color.rgb(change(Color.red(it)), change(Color.green(it)), change(Color.blue(it))) } }, width, height)

    @Test
    fun `it is found above any page, also darker and in shifted colours`() {
        for (page in listOf(Color.WHITE, Color.BLACK, 0xFF1B2B4B.toInt())) {
            val seen = screen(page) { note(it, X, Y) }
            assertTrue(mark.isIn(seen, X.toInt(), Y.toInt()))
            assertTrue("behind a dialog", mark.isIn(seen.changed { it * 2 / 5 }, X.toInt(), Y.toInt()))
            assertTrue("other colours", mark.isIn(seen.changed { (it * 4 / 5 + 40).coerceAtMost(255) }, X.toInt(), Y.toInt()))
        }
    }

    @Test
    fun `it is not found where it is not`() {
        for (page in listOf(Color.WHITE, Color.BLACK, 0xFF1B2B4B.toInt())) assertFalse(mark.isIn(screen(page), X.toInt(), Y.toInt()))
        val seen = screen(Color.WHITE) { note(it, X, Y) }
        assertFalse("as good as black: nobody can read it", mark.isIn(seen.changed { it / 20 }, X.toInt(), Y.toInt()))
        assertFalse("somewhere else", mark.isIn(seen, X.toInt() + 40, Y.toInt()))
        assertFalse("half covered", mark.isIn(screen(Color.WHITE) { note(it, X, Y); it.drawRect(X + 120, Y, X + W, Y + H, Paint().apply { color = Color.WHITE }) }, X.toInt(), Y.toInt()))
        assertFalse("another text on the same ground", mark.isIn(screen(Color.WHITE) { note(it, X, Y, text = "Speichern unter") }, X.toInt(), Y.toInt()))
        assertFalse("an empty screen", mark.isIn(Frame(IntArray(1280 * 800) { Color.BLACK }, 1280, 800), X.toInt(), Y.toInt()))
        for ((x, y) in listOf(-1 to 0, 1279 to 0, 0 to 799)) assertFalse("beyond the edge", mark.isIn(seen, x, y))
    }

    @Test
    fun `the sentence in place of the screen has its size and is readable`() {
        val picture = TextPicture.draw("Pausiert: Android zeigt gerade eine eigene Seite", 1280, 800)
        assertEquals(1280 to 800, picture.width to picture.height)
        assertTrue(picture.pixels.count { it == Color.WHITE } > 1280 * 800 / 100)
    }

    private companion object {
        const val W = 320
        const val H = 56
        const val X = 480f
        const val Y = 40f
    }
}
