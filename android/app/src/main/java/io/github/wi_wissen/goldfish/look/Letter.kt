package io.github.wi_wissen.goldfish.look

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable

/** For a page of the school: its first letter on a colour that stays the same for the same [key]. */
fun letterPicture(resources: Resources, name: String, key: String): Drawable {
    val picture = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(picture)
    canvas.drawColor(COLOURS[Math.floorMod(key.hashCode(), COLOURS.size)])
    val first = name.codePoints().filter(Character::isLetterOrDigit).findFirst()
    val text = if (first.isPresent) String(Character.toChars(first.asInt)).uppercase() else "·"
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = SIZE * 0.56f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    canvas.drawText(text, SIZE / 2f, SIZE / 2f - (paint.ascent() + paint.descent()) / 2, paint)
    return BitmapDrawable(resources, picture)
}

private const val SIZE = 384

/** White can be read on each of them. */
private val COLOURS = intArrayOf(
    0xFF1B6E8C.toInt(), 0xFF3D5A98.toInt(), 0xFF6B4C9A.toInt(), 0xFF9A3F6B.toInt(),
    0xFFA8481C.toInt(), 0xFF7A5400.toInt(), 0xFF3F6F2A.toInt(), 0xFF1E7463.toInt(),
)
