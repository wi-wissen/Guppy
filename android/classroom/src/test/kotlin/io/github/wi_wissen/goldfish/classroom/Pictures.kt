// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.abs
import kotlin.random.Random

/** Made-up screens and a JPEG codec for the tests. */
internal object Pictures : JpegCodec {
    override fun encode(pixels: IntArray, width: Int, height: Int, quality: Int): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        image.setRGB(0, 0, width, height, pixels, 0, width)
        val out = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        ImageIO.createImageOutputStream(out).use { stream ->
            writer.output = stream
            val options = writer.defaultWriteParam
            options.compressionMode = ImageWriteParam.MODE_EXPLICIT
            options.compressionQuality = quality / 100f
            writer.write(null, IIOImage(image, null, null), options)
        }
        writer.dispose()
        return out.toByteArray()
    }

    override fun decode(jpeg: ByteArray, width: Int, height: Int): IntArray? {
        val image = try { ImageIO.read(ByteArrayInputStream(jpeg)) } catch (_: java.io.IOException) { null } ?: return null
        return image.getRGB(0, 0, width, height, null, 0, width)
    }

    /** A desktop: flat areas, lines of "text", and with [photo] a noisy picture. */
    fun screen(width: Int, height: Int, seed: Int, photo: Boolean = true): Frame {
        val pixels = IntArray(width * height)
        fun box(x: Int, y: Int, w: Int, h: Int, colour: (Int, Int) -> Int) {
            for (row in maxOf(0, y) until minOf(height, y + h)) for (column in maxOf(0, x) until minOf(width, x + w)) {
                pixels[row * width + column] = OPAQUE or colour(column, row)
            }
        }
        val random = Random(seed)
        box(0, 0, width, height) { _, _ -> 0x1b2b4b }
        box(width / 10, height / 10, width * 6 / 10, height * 7 / 10) { _, _ -> 0xf2f4f8 }
        repeat(12) { line ->
            val y = height / 10 + 20 + line * 18
            box(width / 10 + 10, y, 40 + random.nextInt(width / 2), 7) { x, row -> if ((x * 7 + row * 3 + seed) % 5 < 2) 0x202020 else 0xf2f4f8 }
        }
        if (photo) {
            val noise = Random(seed + 1)
            box(width / 2, height / 2, width / 3, height / 3) { x, y ->
                (x * 255 / width shl 16) or (y * 255 / height shl 8) or (noise.nextInt(40) + 100)
            }
        }
        box(0, height - 24, width, 24) { x, _ -> (x / 16 * 4111) and 0xffffff }
        return Frame(pixels, width, height)
    }

    fun same(a: Frame, b: Frame): Boolean =
        a.width == b.width && a.height == b.height && a.pixels.indices.all { (a.pixels[it] xor b.pixels[it]) and 0xffffff == 0 }

    /** The mean difference of the colour values. */
    fun difference(a: Frame, b: Frame): Double {
        if (a.width != b.width || a.height != b.height) return 255.0
        var sum = 0L
        for (at in a.pixels.indices) for (shift in intArrayOf(0, 8, 16)) {
            sum += abs((a.pixels[at] ushr shift and 0xff) - (b.pixels[at] ushr shift and 0xff))
        }
        return sum / 3.0 / a.pixels.size
    }

    fun write(file: File, frame: Frame) {
        val buffer = ByteBuffer.allocate(8 + frame.pixels.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(frame.width).putInt(frame.height)
        frame.pixels.forEach { buffer.putInt(it) }
        file.writeBytes(buffer.array())
    }

    fun read(file: File): Frame {
        val buffer = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val width = buffer.getInt()
        val height = buffer.getInt()
        return Frame(IntArray(width * height) { buffer.getInt() }, width, height)
    }
}
