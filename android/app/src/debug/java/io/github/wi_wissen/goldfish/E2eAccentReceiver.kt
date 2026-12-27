package io.github.wi_wissen.goldfish

import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.provider.Settings
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.hct.Hct
import io.github.wi_wissen.goldfish.config.LookColor
import io.github.wi_wissen.goldfish.ui.Schemes

/** Trial only: which way leads to the accent colour a person has chosen, in the other apps too. */
class E2eAccentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val rgb = intent.getStringExtra("color")?.toInt(16) ?: 0
        val manager = WallpaperManager.getInstance(context)
        val answer = runCatching {
            when (intent.getStringExtra("do")) {
                "look" -> context.graph.look.change { choice ->
                    choice.with(LookColor.Seed(rgb)).let { next -> intent.getStringExtra("picture")?.let(next::withWallpaper) ?: next }
                }
                "plain" -> manager.setBitmap(plain(rgb), null, false, intent.getIntExtra("which", WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK))
                "photo" -> manager.setBitmap(context.graph.look.pictures.file(io.github.wi_wissen.goldfish.look.Picture.Collection("beach"), false)!!.let { android.graphics.BitmapFactory.decodeFile(it.path) }, null, false, intent.getIntExtra("which", 1))
                "secure" -> check(Settings.Secure.putString(context.contentResolver, "theme_customization_overlay_packages",
                    """{"android.theme.customization.color_source":"preset","android.theme.customization.system_palette":"${"%06X".format(rgb)}","android.theme.customization.accent_color":"${"%06X".format(rgb)}","android.theme.customization.theme_style":"TONAL_SPOT"}"""))
                "clear" -> check(Settings.Secure.putString(context.contentResolver, "theme_customization_overlay_packages", null))
            }
            "ok"
        }.getOrElse { it.toString() }
        setResult(1, answer + if (Build.VERSION.SDK_INT < 31) " no colours before Android 12" else {
            val android = dynamicLightColorScheme(context).primary.toArgb()
            val guppy = Schemes.of(rgb, false).primary.toArgb()
            " seed %06x hue %.0f | Android %06x hue %.0f | Guppy %06x hue %.0f".format(rgb, hue(rgb), android and 0xffffff, hue(android), guppy and 0xffffff, hue(guppy))
        }, null)
    }

    private fun hue(argb: Int) = Hct.fromInt(argb or (0xff shl 24)).hue

    private fun plain(rgb: Int) = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { Canvas(it).drawColor(rgb or (0xff shl 24)) }
}
