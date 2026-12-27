package io.github.wi_wissen.goldfish.look

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score
import io.github.wi_wissen.goldfish.ui.Schemes
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.pow

/** A picture for the start screen with the colour of the text that stands on it. */
@Stable
class Backdrop(val image: ImageBitmap, val ink: Ink)

/**
 * Black or white text, and how strong a veil of the opposite colour it needs behind it for a contrast of 4.5: [head]
 * under name and clock, [labels] under the names of the apps, which can stand everywhere.
 */
data class Ink(val black: Boolean, val head: Float, val labels: Float) {
    companion object {
        fun of(top: List<Rgb>, all: List<Rgb>): Ink {
            val white = veil(all, black = false)
            val black = veil(all, black = true)
            // On a photo with both, white on a dark veil disturbs less.
            val useBlack = black + 0.15f < white
            return Ink(useBlack, veil(top, useBlack), if (useBlack) black else white)
        }

        /** Enough for the brightest and for the darkest place. */
        private fun veil(places: List<Rgb>, black: Boolean) = (0..20).map { it / 20f }.first { alpha ->
            places.all { place ->
                val behind = place.under(if (black) 1f else 0f, alpha).luminance
                val text = if (black) 0f else 1f
                (maxOf(behind, text) + 0.05f) / (minOf(behind, text) + 0.05f) >= CONTRAST
            }
        }

        private const val CONTRAST = 4.6f
    }
}

/** From 0 to 1. */
data class Rgb(val red: Float, val green: Float, val blue: Float) {
    constructor(argb: Int) : this((argb shr 16 and 0xff) / 255f, (argb shr 8 and 0xff) / 255f, (argb and 0xff) / 255f)

    fun under(gray: Float, alpha: Float) = Rgb(red + (gray - red) * alpha, green + (gray - green) * alpha, blue + (gray - blue) * alpha)

    val luminance: Float get() = 0.2126f * linear(red) + 0.7152f * linear(green) + 0.0722f * linear(blue)

    private fun linear(c: Float) = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
}

/** Reads the wallpapers. Everything here takes time: not on the main thread. */
class Pictures(private val context: Context) {
    private fun open(picture: Picture, dark: Boolean): InputStream = when (picture) {
        is Picture.Collection -> context.assets.open(picture.asset(dark))
        is Picture.School -> picture.file.inputStream()
    }

    /** No smaller than [needed] pixels on its shorter side, if the file has them. */
    private fun decode(picture: Picture, dark: Boolean, seed: Int?, needed: Int): Bitmap? =
        if (picture is Picture.Collection && picture.isDrawn) tones(needed * 8 / 5, needed, seed, dark) else decode(picture, dark, needed)

    private fun decode(picture: Picture, dark: Boolean, needed: Int): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(picture, dark).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= needed) sample *= 2
        open(picture, dark).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    } catch (_: IOException) {
        null
    }

    private var last: Pair<Any, Backdrop>? = null

    /** The last one is kept: several pages show it. [seed] as in [Look.seed], for the picture that is drawn in it. */
    fun backdrop(picture: Picture, dark: Boolean, seed: Int? = null): Backdrop? {
        val metrics = context.resources.displayMetrics
        val needed = minOf(metrics.widthPixels, metrics.heightPixels)
        val drawn = picture is Picture.Collection && picture.isDrawn
        val key = if (drawn) listOf(dark, seed, metrics.widthPixels, metrics.heightPixels) else Triple(picture, dark, needed)
        synchronized(this) { last?.let { if (it.first == key) return it.second } }
        val bitmap = (if (drawn) tones(metrics.widthPixels, metrics.heightPixels, seed, dark) else decode(picture, dark, needed)) ?: return null
        val found = Backdrop(bitmap.asImageBitmap(), ink(bitmap))
        synchronized(this) { last = key to found }
        return found
    }

    fun thumbnail(picture: Picture, dark: Boolean, seed: Int? = null): ImageBitmap? = decode(picture, dark, seed, THUMBNAIL)?.asImageBitmap()

    /** The upper third is where the clock and the name stand. */
    private fun ink(bitmap: Bitmap): Ink {
        val all = bitmap.scale(48, 36).pixels().map(::Rgb)
        return Ink.of(all.take(48 * 12), all)
    }

    private val seeds = ConcurrentHashMap<Picture, Int>()

    /** 0xRRGGBB, null if it has not been looked for yet. */
    fun knownSeed(picture: Picture): Int? = seeds[picture]

    /** The colour that stands out, found as Android does it for its own dynamic colours. */
    fun seed(picture: Picture): Int? = seeds[picture] ?: decode(picture, dark = false, seed = null, needed = SAMPLE)?.let { bitmap ->
        val colors = QuantizerCelebi.quantize(bitmap.scale(SAMPLE, SAMPLE).pixels(), 128)
        (Score.score(colors, 1, null, true).first() and 0xffffff).also { seeds[picture] = it }
    }

    private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    /** Android's wallpaper wants a file, so a picture that comes with the app is unpacked. */
    fun file(picture: Picture, dark: Boolean, seed: Int? = null): File? = when (picture) {
        is Picture.School -> picture.file
        is Picture.Collection -> try {
            File(context.cacheDir, "wallpaper.webp").also { file ->
                if (picture.isDrawn) {
                    file.outputStream().use { tones(DRAWN * 8 / 5, DRAWN, seed, dark).compress(Bitmap.CompressFormat.PNG, 100, it) }
                } else {
                    open(picture, dark).use { input -> file.outputStream().use(input::copyTo) }
                }
            }
        } catch (e: IOException) {
            Log.w("Guppy", "wallpaper not unpacked: ${e.javaClass.simpleName}")
            null
        }
    }

    /**
     * A picture of one calm tone, from which Android takes the hue. The colour itself would be too loud: Android 12 lets
     * the picture shine through for a moment when an app closes. Null before Android 12, which takes no colours from it.
     */
    fun colorFile(seed: Int?, dark: Boolean): File? = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) null else try {
        File(context.cacheDir, "color.png").also { file ->
            val bitmap = createBitmap(PLAIN, PLAIN).apply { eraseColor(Schemes.of(seed, dark).primaryContainer.toArgb()) }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    } catch (_: IOException) {
        null
    }

    private companion object {
        const val PLAIN = 64
        const val THUMBNAIL = 200
        const val DRAWN = 1200
        const val SAMPLE = 112
    }
}
