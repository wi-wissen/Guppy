package io.github.wi_wissen.goldfish.look

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.core.graphics.withClip
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/** [icon]: the app's own in the common shape. [mark]: white lines to be coloured, null if there is nothing good. */
class AppIcon(val icon: Bitmap, val mark: Bitmap?)

/** The one shape of all app icons, whatever the manufacturer of the tablet prefers: between a square and a circle. */
fun iconOutline(size: Float): Path = Path().apply {
    val half = size / 2
    fun along(v: Double) = (half + half * sign(v) * abs(v).pow(2 / ROUNDNESS)).toFloat()
    for (i in 0 until STEPS) {
        val angle = 2 * Math.PI * i / STEPS
        if (i == 0) moveTo(along(cos(angle)), along(sin(angle))) else lineTo(along(cos(angle)), along(sin(angle)))
    }
    close()
}

private const val ROUNDNESS = 4.5
private const val STEPS = 240

/**
 * Makes the icons of the apps alike. How the parts fit together (layers drawn half as large again, old icons put on a
 * background, a computed drawing as the last way) follows Launcher3 of Android, iconloaderlib, Apache License 2.0.
 */
class AppIcons(private val context: Context, private val size: Int = 192) {
    /** [name]: the package of the app, or the host of a website. */
    fun of(name: String, drawable: Drawable): AppIcon {
        val layers = (drawable as? AdaptiveIconDrawable)?.let(::Adaptive) ?: old(drawable)
        return AppIcon(shaped(layers), own(drawable) ?: drawn(name) ?: computed(layers))
    }

    /** Only the icon, [size] x [size], ARGB. */
    fun pixels(drawable: Drawable): IntArray {
        val icon = shaped((drawable as? AdaptiveIconDrawable)?.let(::Adaptive) ?: old(drawable))
        return IntArray(size * size).also { icon.getPixels(it, 0, size, 0, 0, size, size) }
    }

    private fun shaped(layers: Layers): Bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { icon ->
        Canvas(icon).withClip(iconOutline(size.toFloat())) { layers.draw(this) }
    }

    private interface Layers {
        fun draw(canvas: Canvas)
    }

    /** A layer is 108 wide, and a launcher shows 72 of it. */
    private fun Drawable.drawLayer(canvas: Canvas) {
        val margin = (size * AdaptiveIconDrawable.getExtraInsetFraction()).roundToInt()
        val before = copyBounds()
        setBounds(-margin, -margin, size + margin, size + margin)
        draw(canvas)
        bounds = before
    }

    private inner class Adaptive(private val icon: AdaptiveIconDrawable) : Layers {
        override fun draw(canvas: Canvas) {
            canvas.drawColor(Color.WHITE)
            icon.background?.drawLayer(canvas)
            icon.foreground?.drawLayer(canvas)
        }
    }

    /** [part] of a picture, as large as [share] of the icon, on one colour. */
    private inner class OnColor(private val picture: Bitmap, private val part: Rect, private val share: Float, private val color: Int) : Layers {
        override fun draw(canvas: Canvas) {
            canvas.drawColor(color)
            val scale = size * share / maxOf(part.width(), part.height())
            canvas.save()
            canvas.translate(size / 2f - part.exactCenterX() * scale, size / 2f - part.exactCenterY() * scale)
            canvas.scale(scale, scale)
            canvas.drawBitmap(picture, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            canvas.restore()
        }
    }

    /** An icon from before Android 8, with a shape of its own. */
    private fun old(drawable: Drawable): Layers {
        val picture = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(Canvas(picture))
        val pixels = picture.all()
        val part = Rect(size, size, 0, 0)
        for (i in pixels.indices) if (Color.alpha(pixels[i]) >= 128) part.union(i % size, i / size, i % size + 1, i / size + 1)
        if (part.isEmpty) return OnColor(picture, Rect(0, 0, size, size), 1f, Color.WHITE)
        val edge = edge(pixels, part)
        if (edge != null) return OnColor(picture, part, 1f, edge)
        val seen = pixels.filter { Color.alpha(it) >= 128 }
        val pale = seen.count { minOf(Color.red(it), Color.green(it), Color.blue(it)) > 215 } > seen.size * 0.7
        return OnColor(picture, part, LOGO, if (pale) DARK else Color.WHITE)
    }

    /** The one colour just inside its edge, be it a square or a circle: a background of its own, which can be continued. */
    private fun edge(pixels: IntArray, part: Rect): Int? {
        val inset = maxOf(2, (minOf(part.width(), part.height()) * 0.05f).roundToInt())
        val square = (20..80 step 5).flatMap { percent ->
            val x = part.left + part.width() * percent / 100
            val y = part.top + part.height() * percent / 100
            listOf(x to part.top + inset, x to part.bottom - 1 - inset, part.left + inset to y, part.right - 1 - inset to y)
        }
        val circle = (0 until 48).map { step ->
            val angle = 2 * Math.PI * step / 48
            fun along(from: Int, width: Int, share: Double) = (from + width / 2.0 + (width / 2.0 - inset) * share).toInt()
            along(part.left, part.width(), cos(angle)) to along(part.top, part.height(), sin(angle))
        }
        return ground(pixels, square) ?: ground(pixels, circle)
    }

    private fun ground(pixels: IntArray, at: List<Pair<Int, Int>>): Int? {
        val places = at.map { (x, y) -> pixels[y * size + x] }
        if (places.any { Color.alpha(it) < 250 }) return null
        fun median(part: (Int) -> Int) = places.map(part).sorted()[places.size / 2]
        val middle = Color.rgb(median(Color::red), median(Color::green), median(Color::blue))
        // The drawing itself may reach the side here and there.
        val alike = places.count { abs(Color.red(it) - Color.red(middle)) + abs(Color.green(it) - Color.green(middle)) + abs(Color.blue(it) - Color.blue(middle)) < 90 }
        return middle.takeIf { alike >= places.size * 0.75 }
    }

    // --- The drawing in one colour -----------------------------------------------------------------

    /** The app brings one itself, from Android 13 on. */
    private fun own(drawable: Drawable): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val layer = (drawable as? AdaptiveIconDrawable)?.monochrome ?: return null
        return mark { layer.drawLayer(it) }
    }

    /** Somebody has drawn one for this app or website. */
    private fun drawn(name: String): Bitmap? = AppDrawings.find(name)?.let(context::getDrawable)?.let { drawing ->
        val margin = (size * (1 - DRAWING) / 2).roundToInt()
        drawing.setBounds(margin, margin, size - margin, size - margin)
        mark(drawing::draw)
    }

    private fun mark(draw: (Canvas) -> Unit): Bitmap? {
        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(result).withClip(iconOutline(size.toFloat())) { draw(this) }
        val pixels = result.all()
        for (i in pixels.indices) pixels[i] = (pixels[i] and ALPHA) or WHITE
        return finished(pixels)
    }

    /**
     * From the brightness of the icon. This is the algorithm of MonochromeIconFactory in Android's Launcher3
     * (Copyright (C) 2024 The Android Open Source Project, Apache License 2.0), rewritten in Kotlin: stretch the
     * brightness to the full range, make what lies at the edge transparent, then strengthen the contrast. Stronger here,
     * so that the gradient of a background disappears.
     */
    private fun computed(layers: Layers): Bitmap? {
        val picture = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        layers.draw(Canvas(picture))
        val pixels = picture.all()
        val gray = IntArray(pixels.size) { (Color.red(pixels[it]) + Color.green(pixels[it]) + Color.blue(pixels[it])) / 3 }
        val low = gray.min()
        val range = gray.max() - low
        if (range < MIN_RANGE) return null
        val rows = size * (size / 12)
        val edge = (gray.take(rows) + gray.takeLast(rows)).average()
        val flip = (edge - low) / range > 0.5
        for (i in gray.indices) {
            val stretched = (gray[i] - low) / range.toFloat()
            val p = (((if (flip) 1 - stretched else stretched) - 0.35f) / 0.35f).coerceIn(0f, 1f)
            pixels[i] = ((p * p * (3 - 2 * p) * 255).roundToInt() shl 24) or WHITE
        }
        val all = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        return mark { it.drawBitmap(all, 0f, 0f, null) }
    }

    /** Null: almost nothing or almost everything is filled, so nobody would know the app by it. */
    private fun finished(pixels: IntArray): Bitmap? {
        val filled = pixels.sumOf { (it ushr 24).toLong() } / 255.0 / pixels.size
        if (filled !in 0.03..0.6) return null
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun Bitmap.all() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    private companion object {
        const val LOGO = 0.62f
        const val DRAWING = 0.8f // the drawings have a margin of their own
        const val MIN_RANGE = 40
        const val WHITE = 0xffffff
        const val ALPHA = 0xff000000.toInt()
        val DARK = Color.rgb(0x2b, 0x30, 0x3a)
    }
}
