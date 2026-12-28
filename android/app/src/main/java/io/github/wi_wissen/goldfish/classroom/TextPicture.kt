package io.github.wi_wissen.goldfish.classroom

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint

/** A sentence in place of the screen. As a picture every teacher's tablet and Goldfish OS can show it. */
object TextPicture {
    fun draw(text: String, width: Int, height: Int): Frame {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(BACK)
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = minOf(width, height) / 12f // to be read in the small picture of the overview as well
        }
        val lines = StaticLayout.Builder.obtain(text, 0, text.length, paint, width * 4 / 5).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        canvas.translate(width / 10f, (height - lines.height) / 2f)
        lines.draw(canvas)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()
        return Frame(pixels, width, height)
    }

    private const val BACK = 0xFF1B2B4B.toInt()
}
