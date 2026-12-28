package io.github.wi_wissen.goldfish.look

import io.github.wi_wissen.goldfish.config.Accent
import io.github.wi_wissen.goldfish.config.AccountLook
import io.github.wi_wissen.goldfish.config.Appearance
import io.github.wi_wissen.goldfish.config.GuppyLook
import io.github.wi_wissen.goldfish.config.LookColor
import io.github.wi_wissen.goldfish.config.Style
import java.io.File

/** The pictures a person or the school can choose. The files are in assets/wallpapers. */
object Wallpapers {
    /** The photo every tablet begins with. The same in the dark theme. */
    const val DEFAULT = "blossoms"

    /** Guppy's own collection. The pictures drawn by scripts/wallpapers.py have a second file for the dark theme. */
    val OWN = listOf(DEFAULT, TONES, "goldfish", "reef", "waves", "bubbles", "shapes", "lilies", "scales")

    /** The selection of Goldfish OS. Only these ids can stand in `.goldfish.json`. */
    val GOLDFISH = listOf("beach", "mountains-sunset", "elephant", "kitten", "mountains-stars", "flowers", "jellyfish")
    val IDS = (OWN + GOLDFISH).toSet()

    /** No file: [tones] draws it in the colours of the theme. */
    const val TONES = "tones"
}

/** A picture for the start screen. */
sealed interface Picture {
    data class Collection(val id: String) : Picture {
        val isDrawn get() = id == Wallpapers.TONES

        fun asset(dark: Boolean) = "wallpapers/$id${if (dark && id in Wallpapers.OWN && id != Wallpapers.DEFAULT) "-dark" else ""}.webp"
    }

    /** The school's own file. [changed] tells a new picture from the one before. */
    data class School(val file: File, val changed: Long) : Picture
}

/** GNOME's nine accent colours, the values of libadwaita as in Goldfish OS. */
val Accent.rgb: Int
    get() = when (this) {
        Accent.BLUE -> 0x3584e4
        Accent.TEAL -> 0x2190a4
        Accent.GREEN -> 0x3a944a
        Accent.YELLOW -> 0xc88800
        Accent.ORANGE -> 0xed5b00
        Accent.RED -> 0xe62d42
        Accent.PINK -> 0xd56199
        Accent.PURPLE -> 0x9141ac
        Accent.SLATE -> 0x6f8396
    }

/**
 * What a person has chosen: [account] is shared with the computers of Goldfish OS, [guppy] holds what exists only on
 * Android and wins.
 */
data class Choice(val account: AccountLook = AccountLook(), val guppy: GuppyLook = GuppyLook()) {
    val color: LookColor? get() = guppy.color ?: account.accent?.let { LookColor.Seed(it.rgb) }

    /** An id, [AccountLook.SCHOOL_WALLPAPER], or null: nothing chosen. */
    val wallpaper: String? get() = guppy.wallpaper ?: account.wallpaper

    fun with(style: Style) = copy(account = account.copy(style = style))

    /** Null: the colour of the school. */
    fun with(accent: Accent?) = Choice(account.copy(accent = accent), guppy.copy(color = null))

    /** The accent colour stays as it is on the computers. */
    fun with(color: LookColor) = copy(guppy = guppy.copy(color = color))

    fun withThemedIcons(on: Boolean) = copy(guppy = guppy.copy(themedIcons = on))

    fun withWallpaper(id: String) =
        if (id in Wallpapers.OWN) copy(guppy = guppy.copy(wallpaper = id)) else Choice(account.copy(wallpaper = id), guppy.copy(wallpaper = null))
}

/** What holds for the tablet now. */
data class Look(
    val style: Style = Style.LIGHT,
    /** Null: the colours of Goldfish. */
    val color: LookColor? = null,
    val picture: Picture = Picture.Collection(Wallpapers.DEFAULT),
    /** The colour the scheme is computed from, 0xRRGGBB. Null as for [color], or while the picture is still being looked at. */
    val seed: Int? = null,
    val themedIcons: Boolean = false,
) {
    companion object {
        /** First the person, then the school ([appearance], [themedIcons], or [own]: its own picture), then the default. */
        fun of(choice: Choice, appearance: Appearance?, own: Picture.School?, themedIcons: Boolean = false): Look {
            val color = choice.color ?: appearance?.accent?.let { LookColor.Seed(it.rgb) }
            return Look(
                style = choice.account.style ?: appearance?.style ?: Style.LIGHT,
                color = color,
                picture = choice.wallpaper?.takeIf { it in Wallpapers.IDS }?.let(Picture::Collection) ?: ofSchool(appearance, own),
                seed = (color as? LookColor.Seed)?.rgb,
                themedIcons = choice.guppy.themedIcons ?: themedIcons,
            )
        }

        fun ofSchool(appearance: Appearance?, own: Picture.School?): Picture =
            own ?: Picture.Collection(appearance?.wallpaper?.takeIf { it in Wallpapers.IDS } ?: Wallpapers.DEFAULT)
    }
}
