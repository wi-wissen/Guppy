package io.github.wi_wissen.goldfish.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The scalloped circle of Material 3 Expressive. [depth] 0 is a plain circle, so it can grow out of one. Material's own
 * MaterialShapes are still experimental in material3 1.5.
 */
data class CookieShape(val depth: Float = 0.06f, val lobes: Int = 9) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path()
        for (i in 0 until STEPS) {
            val angle = 2 * PI * i / STEPS
            val r = (1 + depth * cos(lobes * angle)) / (1 + depth)
            val x = (size.width / 2 * (1 + r * sin(angle))).toFloat()
            val y = (size.height / 2 * (1 - r * cos(angle))).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }

    private companion object {
        const val STEPS = 180
    }
}
