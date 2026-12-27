// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import java.nio.ByteBuffer

/** Switches that stay on until switched off or until a restart. [id]: command and state key of the protocol. */
public enum class Block(public val id: String) {
    INTERNET("internet"),
    WEBFILTER("webfilter"),
    DRIVES("drives"),
    LOCALSEND("localsend"),
    STORAGE("storage"),
    MEDIA("media"),
    ;

    internal companion object {
        fun of(id: Any?): Block? = entries.firstOrNull { it.id == id }
    }
}

/** What a device offers, the field "features" of its state. */
public enum class Feature(public val id: String) {
    LOCK("lock"),
    INTERNET("internet"),
    WEBFILTER("webfilter"),
    DRIVES("drives"),
    LOCALSEND("localsend"),
    STORAGE("storage"),
    MEDIA("media"),
    REBOOT("reboot"),
    RESET("reset"),
    KIOSK("kiosk"),
    SIGN("sign"),
    SHOW("show"),
    CONTROL("control"),

    /** Goldfish OS only. */
    POWEROFF("poweroff"),

    /** Goldfish OS only: Wake-on-LAN. */
    WAKE("wake"),
    ;

    public companion object {
        /** What a device offers that sends no list: Goldfish OS before the list existed. */
        public val LEGACY: Set<Feature> = entries.toSet() - RESET - KIOSK

        /** What Guppy offers. */
        public val ANDROID: Set<Feature> = entries.toSet() - POWEROFF - WAKE

        internal fun of(id: Any?): Feature? = entries.firstOrNull { it.id == id }

        internal fun of(block: Block): Feature = entries.first { it.id == block.id }

        /** The field "features"; unknown names are left out, no list at all means [LEGACY]. */
        internal fun read(value: Any?): Set<Feature> =
            if (value is List<*>) value.take(MAX_FEATURES).mapNotNullTo(linkedSetOf(), ::of) else LEGACY

        private const val MAX_FEATURES = 64
    }
}

/** What a pupil can raise ("Melden"), in the order of the menu. The words are those of Goldfish OS. */
public enum class Sign(public val id: String, public val en: String, public val de: String) {
    QUESTION("question", "Question", "Frage"),
    THUMBS_UP("thumbs-up", "Thumbs up", "Daumen hoch"),
    THUMBS_DOWN("thumbs-down", "Thumbs down", "Daumen runter"),
    DONE("done", "Done", "Fertig"),
    BREAK("break", "Break", "Pause"),
    SLOWER("slower", "Slower, please", "Bitte langsamer"),
    FASTER("faster", "Faster, please", "Bitte schneller"),
    ;

    internal companion object {
        fun of(id: Any?): Sign? = entries.firstOrNull { it.id == id }
    }
}

public enum class ViewMode(internal val id: String) {
    WATCH("watch"),
    CONTROL("control"),
}

public enum class ShowMode(internal val id: String) {
    FULLSCREEN("fullscreen"),
    WINDOW("window"),
    ;

    internal companion object {
        fun of(id: Any?): ShowMode? = entries.firstOrNull { it.id == id }
    }
}

/** Of the overview picture. */
public enum class PictureState(internal val id: String) {
    OK("ok"),
    OFF("off"),
    STARTING("starting"),
    NONE("none"),
    PAUSED("paused"),

    /** The device setup is open on the tablet: a neutral picture, and no input. */
    PRIVATE("private"),
    ;

    internal companion object {
        fun of(id: Any?): PictureState? = entries.firstOrNull { it.id == id }
    }
}

/**
 * A picture: 0xAARRGGBB, row after row without gaps, as Bitmap.getPixels and setPixels use it. The array
 * must not change afterwards.
 */
public class Frame(public val pixels: IntArray, public val width: Int, public val height: Int) {
    init {
        require(width in 1..MAX_SIDE && height in 1..MAX_SIDE && pixels.size == width * height) {
            "a picture of $width x $height with ${pixels.size} pixels"
        }
    }

    public companion object {
        internal const val MAX_SIDE = 8192

        /** From ImageReader's RGBA_8888 plane; [rowStride] in bytes. The position of [buffer] does not change. */
        public fun fromRgba(buffer: ByteBuffer, width: Int, height: Int, rowStride: Int): Frame {
            require(rowStride >= width * 4)
            val pixels = IntArray(width * height)
            val source = buffer.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val base = source.position()
            val row = IntArray(width)
            for (y in 0 until height) {
                source.position(base + y * rowStride)
                source.asIntBuffer().get(row)
                val at = y * width
                for (x in 0 until width) {
                    val abgr = row[x]
                    pixels[at + x] = OPAQUE or (abgr and 0xff00) or (abgr and 0xff shl 16) or (abgr ushr 16 and 0xff)
                }
            }
            return Frame(pixels, width, height)
        }
    }
}

internal const val OPAQUE: Int = 0xff shl 24

/** JPEG with Android's Bitmap. Called from several threads. */
public interface JpegCodec {
    public fun encode(pixels: IntArray, width: Int, height: Int, quality: Int): ByteArray

    /** [jpeg] is a JPEG of exactly [width] x [height]: its header has been read. null: damaged. */
    public fun decode(jpeg: ByteArray, width: Int, height: Int): IntArray?
}

/** A device name: room and number, as in the host certificate. */
internal val DEVICE_NAME = Regex("[a-z0-9]{1,32}-[a-z0-9]{1,32}")

/** A room or a seat. */
internal val SHORT_NAME = Regex("[a-z0-9._-]{1,32}")

/** An Android application ID. */
internal val PACKAGE_NAME = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
internal const val MAX_PACKAGE_NAME = 223

/** One line for people out of a text from the network. */
internal fun cleanText(value: Any?, max: Int): String =
    if (value !is String) "" else value.filterNot { it.isISOControl() || it.category == CharCategory.FORMAT || it.category == CharCategory.LINE_SEPARATOR || it.category == CharCategory.PARAGRAPH_SEPARATOR }.trim().take(max)

/** Why a block in force does not hold completely: "incomplete" in the state of a tablet. */
public enum class Gap(public val id: String) {
    /** The app for files of Android could not be stopped. */
    FILES("files"),

    /** Something a newer tablet knows. */
    OTHER("other");

    internal companion object {
        fun read(value: Any?): Set<Gap> = (value as? List<*>).orEmpty().take(8).filterIsInstance<String>()
            .mapTo(linkedSetOf()) { id -> entries.firstOrNull { it.id == id } ?: OTHER }
    }
}
