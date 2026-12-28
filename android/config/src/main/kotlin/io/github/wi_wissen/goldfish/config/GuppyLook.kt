// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

/** A colour that Goldfish OS does not know, for `.guppy.json`. */
public sealed interface LookColor {
    /** Chosen freely: 0xRRGGBB, from which the whole scheme is computed. */
    public data class Seed(val rgb: Int) : LookColor

    /** Taken from the wallpaper. */
    public data object Picture : LookColor
}

/**
 * The part of "Darstellung" that exists only on Android: `.guppy.json` beside `.goldfish.json` in the root of the
 * person's own drive. Goldfish OS writes back only what it knows, so nothing of this can stand in its file. The same
 * rules hold as for [AccountLook]: hostile input, a value that is not valid is left out, a file that is not valid is
 * empty.
 */
public data class GuppyLook(
    /** The id of a picture that only Android has. Wins over the one in `.goldfish.json`. */
    val wallpaper: String? = null,
    /** Wins over the accent colour in `.goldfish.json`. */
    val color: LookColor? = null,
    /** App icons as drawings in the colour of the theme, not as the apps have them. Null: as the school has it. */
    val themedIcons: Boolean? = null,
) {
    public fun toBytes(): ByteArray {
        val fields = listOfNotNull(
            "\"version\": $VERSION",
            wallpaper?.takeIf(AccountLook.ID::matches)?.let { "\"wallpaper\": \"$it\"" },
            when (color) {
                null -> null
                LookColor.Picture -> "\"color\": \"$FROM_PICTURE\""
                is LookColor.Seed -> "\"color\": \"#%06x\"".format(color.rgb and 0xffffff)
            },
            themedIcons?.let { "\"themed_icons\": $it" },
        )
        return fields.joinToString(",\n", "{\n", "\n}\n") { " $it" }.toByteArray()
    }

    public companion object {
        public const val FILE_NAME: String = ".guppy.json"
        public const val MAX_BYTES: Int = 4096
        private const val VERSION = 1
        private const val FROM_PICTURE = "wallpaper"
        private val COLOR = Regex("#[0-9a-fA-F]{6}")

        /**
         * [wallpapers]: the ids of the pictures that only Android has. Null accepts every id that is well formed: for
         * writing the file back, so that a picture of a newer version is not lost.
         */
        public fun parse(bytes: ByteArray, wallpapers: Set<String>?): GuppyLook {
            val root = parseLook(FILE_NAME, MAX_BYTES, bytes) ?: return GuppyLook()
            val version = (root.entries["version"] as? Node.Num)?.value
            if (version != VERSION.toDouble()) return GuppyLook()
            fun text(key: String) = (root.entries[key] as? Node.Str)?.value
            val color = text("color")
            return GuppyLook(
                wallpaper = text("wallpaper")?.takeIf { if (wallpapers == null) AccountLook.ID.matches(it) else it in wallpapers },
                color = when {
                    color == null -> null
                    color == FROM_PICTURE -> LookColor.Picture
                    COLOR.matches(color) -> LookColor.Seed(color.drop(1).toInt(16))
                    else -> null
                },
                themedIcons = (root.entries["themed_icons"] as? Node.Bool)?.value,
            )
        }
    }
}

/** The object of a small file that a pupil can change, null if it is anything else. */
internal fun parseLook(name: String, limit: Int, bytes: ByteArray): Node.Obj? {
    // A byte order mark is not valid here, and decodeText would accept it.
    if (bytes.size > limit || bytes.firstOrNull()?.toInt()?.and(0xff) in setOf(0xef, 0xfe, 0xff)) return null
    return try {
        JsonParser.parse(name, bytes, strict = true) as? Node.Obj
    } catch (_: ProblemException) {
        null
    }
}
