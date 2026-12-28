package io.github.wi_wissen.goldfish.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.DynamicScheme
import com.materialkolor.scheme.SchemeTonalSpot
import com.materialkolor.scheme.SchemeVibrant

/**
 * Material's colour roles, computed from one colour with Google's own algorithm in the version of Material 3 Expressive
 * (2025). So every Android from 11 on has the same colours, not only those with dynamic colour of their own.
 */
/**
 * The ground of a single-colour icon and of a folder: a tone away from the containers, in which the wallpaper is drawn.
 * Otherwise an icon that stands on one of its shapes would vanish.
 */
val ColorScheme.iconGround: Color get() {
    val dark = onPrimaryContainer.luminance() > primaryContainer.luminance() // there the shapes of the wallpaper are fainter
    return lerp(primaryContainer, onPrimaryContainer, if (dark) 0.08f else 0.18f)
}

object Schemes {
    /** [seed] is 0xRRGGBB, null: the colours of Goldfish. */
    fun of(seed: Int?, dark: Boolean): ColorScheme {
        if (seed == null) return goldfish(dark)
        return roles(SchemeTonalSpot(hct(0xff000000.toInt() or seed), dark, 0.0, SPEC, DynamicScheme.Platform.PHONE))
    }

    /**
     * The orange fish in navy water. The surfaces are those of Goldfish OS. White on the orange is hard to read, so in
     * the light theme navy does the work. The containers are pale blue: whole rows of icons in orange would be too loud.
     */
    private fun goldfish(dark: Boolean): ColorScheme {
        val fish = roles(SchemeVibrant(hct(Brand.Orange.toArgb()), dark, 0.0, SPEC, DynamicScheme.Platform.PHONE))
        val water = roles(SchemeTonalSpot(hct(Brand.Navy.toArgb()), dark, 0.0, SPEC, DynamicScheme.Platform.PHONE)).copy(
            primary = if (dark) fish.primary else Brand.Navy,
            onPrimary = if (dark) fish.onPrimary else Color.White,
            primaryContainer = if (dark) Color(0xFF33456C) else Color(0xFFCFDBF5),
            onPrimaryContainer = if (dark) Color(0xFFDCE4F8) else Brand.Navy,
            surfaceTint = if (dark) fish.surfaceTint else Brand.Navy,
        )
        return if (dark) {
            water.copy(
                background = Brand.DeepNavy, onBackground = Color(0xFFE4E9F4), surface = Brand.DeepNavy, onSurface = Color(0xFFE4E9F4),
                surfaceDim = Brand.DeepNavy, surfaceBright = Color(0xFF30446B),
                surfaceContainerLowest = Color(0xFF0B1220), surfaceContainerLow = Color(0xFF172440), surfaceContainer = Brand.Navy,
                surfaceContainerHigh = Color(0xFF223456), surfaceContainerHighest = Color(0xFF2A3D62),
                surfaceVariant = Color(0xFF2B3A5A), onSurfaceVariant = Color(0xFFB9C3D8),
                secondaryContainer = Color(0xFF33456C), onSecondaryContainer = Color(0xFFDCE4F8),
                tertiary = Brand.Amber, onTertiary = Color(0xFF3B2700), tertiaryContainer = Color(0xFF5C4100), onTertiaryContainer = Color(0xFFFFE2AB),
                outline = Color(0xFF8592AD), outlineVariant = Color(0xFF3A4A6B),
            )
        } else {
            water.copy(
                background = Brand.Light, onBackground = Brand.Navy, surface = Brand.Light, onSurface = Brand.Navy,
                surfaceDim = Color(0xFFD5DBE6), surfaceBright = Brand.Light,
                surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFE9EDF4),
                surfaceContainerHigh = Color(0xFFE3E8F1), surfaceContainerHighest = Color(0xFFDDE3EE),
                surfaceVariant = Color(0xFFDFE4EE), onSurfaceVariant = Color(0xFF48546C),
                secondaryContainer = Color(0xFFCFDBF5), onSecondaryContainer = Brand.Navy,
                tertiary = Color(0xFF7A5400), onTertiary = Color.White, tertiaryContainer = Color(0xFFFFE2AB), onTertiaryContainer = Color(0xFF3B2700),
                outline = Color(0xFF75819A), outlineVariant = Color(0xFFC5CCDA),
            )
        }
    }

    private val SPEC = ColorSpec.SpecVersion.SPEC_2025

    private fun hct(argb: Int) = Hct.fromInt(argb)

    private fun roles(s: DynamicScheme) = ColorScheme(
        primary = Color(s.primary),
        onPrimary = Color(s.onPrimary),
        primaryContainer = Color(s.primaryContainer),
        onPrimaryContainer = Color(s.onPrimaryContainer),
        inversePrimary = Color(s.inversePrimary),
        secondary = Color(s.secondary),
        onSecondary = Color(s.onSecondary),
        secondaryContainer = Color(s.secondaryContainer),
        onSecondaryContainer = Color(s.onSecondaryContainer),
        tertiary = Color(s.tertiary),
        onTertiary = Color(s.onTertiary),
        tertiaryContainer = Color(s.tertiaryContainer),
        onTertiaryContainer = Color(s.onTertiaryContainer),
        background = Color(s.background),
        onBackground = Color(s.onBackground),
        surface = Color(s.surface),
        onSurface = Color(s.onSurface),
        surfaceVariant = Color(s.surfaceVariant),
        onSurfaceVariant = Color(s.onSurfaceVariant),
        surfaceTint = Color(s.surfaceTint),
        inverseSurface = Color(s.inverseSurface),
        inverseOnSurface = Color(s.inverseOnSurface),
        error = Color(s.error),
        onError = Color(s.onError),
        errorContainer = Color(s.errorContainer),
        onErrorContainer = Color(s.onErrorContainer),
        outline = Color(s.outline),
        outlineVariant = Color(s.outlineVariant),
        scrim = Color(s.scrim),
        surfaceBright = Color(s.surfaceBright),
        surfaceDim = Color(s.surfaceDim),
        surfaceContainer = Color(s.surfaceContainer),
        surfaceContainerHigh = Color(s.surfaceContainerHigh),
        surfaceContainerHighest = Color(s.surfaceContainerHighest),
        surfaceContainerLow = Color(s.surfaceContainerLow),
        surfaceContainerLowest = Color(s.surfaceContainerLowest),
        primaryFixed = Color(s.primaryFixed),
        primaryFixedDim = Color(s.primaryFixedDim),
        onPrimaryFixed = Color(s.onPrimaryFixed),
        onPrimaryFixedVariant = Color(s.onPrimaryFixedVariant),
        secondaryFixed = Color(s.secondaryFixed),
        secondaryFixedDim = Color(s.secondaryFixedDim),
        onSecondaryFixed = Color(s.onSecondaryFixed),
        onSecondaryFixedVariant = Color(s.onSecondaryFixedVariant),
        tertiaryFixed = Color(s.tertiaryFixed),
        tertiaryFixedDim = Color(s.tertiaryFixedDim),
        onTertiaryFixed = Color(s.onTertiaryFixed),
        onTertiaryFixedVariant = Color(s.onTertiaryFixedVariant),
    )
}
