// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * "Darstellung" of a signed-in person: `.goldfish.json` in the root of their own drive, the same file and
 * rules as goldfish_appearance.py of Goldfish OS. The person can write anything into it, so it is hostile
 * input: a value that is not valid is left out, and a file that is not valid is empty.
 */
public data class AccountLook(
    val style: Style? = null,
    val accent: Accent? = null,
    /** "school" or the id of a picture of the selection. */
    val wallpaper: String? = null,
    /** From -1.0 to 1.0. */
    val mouseSpeed: Double? = null,
    val touchpadSpeed: Double? = null,
    val layout: DesktopLayout? = null,
) {
    /** The file's bytes, as Goldfish OS writes them. */
    public fun toBytes(): ByteArray {
        val fields = listOfNotNull(
            style?.let { "style" to quoted(it.name) },
            accent?.let { "accent" to quoted(it.name) },
            wallpaper?.takeIf(ID::matches)?.let { "wallpaper" to "\"$it\"" },
            mouseSpeed?.let(::speed)?.let { "mouse_speed" to it.toString() },
            touchpadSpeed?.let(::speed)?.let { "touchpad_speed" to it.toString() },
            layout?.let { "layout" to quoted(it.name) },
        )
        if (fields.isEmpty()) return "{}\n".toByteArray()
        return fields.joinToString(",\n", "{\n", "\n}\n") { (key, value) -> " \"$key\": $value" }.toByteArray()
    }

    public companion object {
        public const val FILE_NAME: String = ".goldfish.json"
        public const val MAX_BYTES: Int = 4096
        public const val SCHOOL_WALLPAPER: String = "school"
        private val ID = Regex("[a-z0-9][a-z0-9-]*")

        private fun quoted(name: String) = "\"${name.lowercase()}\""

        private fun speed(value: Double): Double? {
            if (!value.isFinite()) return null
            return BigDecimal(value.coerceIn(-1.0, 1.0)).setScale(2, RoundingMode.HALF_EVEN).toDouble()
        }

        /** [wallpapers]: the ids of the pictures this device has. */
        public fun parse(bytes: ByteArray, wallpapers: Set<String>): AccountLook {
            // A byte order mark is not valid here, and decodeText would accept it.
            if (bytes.size > MAX_BYTES || bytes.firstOrNull()?.toInt()?.and(0xff) in setOf(0xef, 0xfe, 0xff)) return AccountLook()
            val root = try {
                JsonParser.parse(FILE_NAME, bytes, strict = true) as? Node.Obj
            } catch (_: ProblemException) {
                null
            } ?: return AccountLook()
            fun text(key: String) = (root.entries[key] as? Node.Str)?.value
            fun number(key: String) = (root.entries[key] as? Node.Num)?.value?.let(::speed)
            return AccountLook(
                style = Style.entries.firstOrNull { it.name.lowercase() == text("style") },
                accent = Accent.entries.firstOrNull { it.name.lowercase() == text("accent") },
                wallpaper = text("wallpaper")?.takeIf { it == SCHOOL_WALLPAPER || it in wallpapers },
                mouseSpeed = number("mouse_speed"),
                touchpadSpeed = number("touchpad_speed"),
                layout = DesktopLayout.entries.firstOrNull { it.name.lowercase() == text("layout") },
            )
        }
    }
}
