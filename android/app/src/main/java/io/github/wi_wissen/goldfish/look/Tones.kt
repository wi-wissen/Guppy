package io.github.wi_wissen.goldfish.look

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import io.github.wi_wissen.goldfish.ui.Schemes
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The calm wallpaper every tablet begins with: a few of Material's shapes at the edges, in the tones of the theme. It is
 * drawn here and not a file, so that it follows the colour a person chooses. [seed] as in [Look.seed].
 */
internal fun tones(width: Int, height: Int, seed: Int?, dark: Boolean): Bitmap {
    val colors = Schemes.of(seed, dark)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    val w = width.toFloat()
    val h = height.toFloat()
    paint.shader = LinearGradient(0f, 0f, w, h, colors.surfaceContainerHigh.toArgb(), colors.surface.toArgb(), Shader.TileMode.CLAMP)
    canvas.drawRect(0f, 0f, w, h, paint)
    paint.shader = null
    fun shape(color: Color, alpha: Float, x: Float, y: Float, radius: Float, lobes: Int, depth: Float) {
        paint.color = color.copy(alpha = alpha).toArgb()
        canvas.drawPath(scallop(lobes, depth).apply { transform(Matrix().apply { setScale(radius, radius); postTranslate(x, y) }) }, paint)
    }
    val side = maxOf(w, h)
    shape(colors.primaryContainer, if (dark) 0.45f else 0.6f, w - side * 0.10f, side * 0.10f, side * 0.26f, 9, 0.07f)
    shape(colors.tertiaryContainer, if (dark) 0.35f else 0.5f, w * 0.64f, h * 0.17f, side * 0.085f, 0, 0f)
    shape(colors.secondaryContainer, if (dark) 0.5f else 0.7f, side * 0.11f, h + side * 0.01f, side * 0.25f, 4, 0.12f)
    return bitmap
}

/** With a radius of 1 around 0. */
private fun scallop(lobes: Int, depth: Float) = Path().apply {
    for (i in 0 until STEPS) {
        val angle = 2 * PI * i / STEPS
        val r = (1 + depth * cos(lobes * angle)) / (1 + depth)
        val x = (r * sin(angle)).toFloat()
        val y = (-r * cos(angle)).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

private const val STEPS = 360
