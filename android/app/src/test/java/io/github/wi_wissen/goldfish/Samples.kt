package io.github.wi_wissen.goldfish

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.controls.ControlsState
import io.github.wi_wissen.goldfish.look.AppIcons
import io.github.wi_wissen.goldfish.look.letterPicture
import io.github.wi_wissen.goldfish.ui.NoticeApp
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.StartTile

/** Apps and pages for the pictures. Their icons go the same way as those of a tablet, through [AppIcons]. */
class Samples(private val context: Context) {
    class App(val label: String, val packageName: String, val icon: Drawable)

    val maker = AppIcons(context)

    fun layer(name: String): Drawable =
        BitmapDrawable(context.resources, requireNotNull(javaClass.getResourceAsStream("/icons/$name.png")).use(BitmapFactory::decodeStream))

    private val white = ColorDrawable(Color.WHITE)

    /** Real, free ones, see src/test/resources/icons. */
    val apps by lazy {
        listOf(
            App("LocalSend", "org.localsend.localsend_app", AdaptiveIconDrawable(white, layer("localsend-foreground"), layer("localsend-monochrome"))),
            App("Kiwix", "org.kiwix.kiwixmobile", AdaptiveIconDrawable(white, layer("kiwix-foreground"), layer("kiwix-foreground"))),
            App("phyphox", "de.rwth_aachen.phyphox", layer("phyphox-legacy")),
            App("AnkiDroid", "com.ichi2.anki", AdaptiveIconDrawable(layer("ankidroid-background"), layer("ankidroid-foreground"), layer("ankidroid-monochrome"))),
            App("VLC", "org.videolan.vlc", AdaptiveIconDrawable(layer("vlc-background"), layer("vlc-foreground"), layer("vlc-monochrome"))),
            App("Wikipedia", "org.wikipedia", AdaptiveIconDrawable(ColorDrawable(0xFFF3F4F5.toInt()), layer("wikipedia-foreground"), layer("wikipedia-foreground"))),
        )
    }

    /** What a tablet really has when a school changes nothing. For the pictures people see, on the website too. */
    val standard by lazy {
        fun fossify(label: String, name: String) =
            App(label, "org.fossify.$name", layer("fossify-${if (name == "math") "calculator" else name}").let { AdaptiveIconDrawable(ColorDrawable(0xFF106D20.toInt()), it, it) })
        listOf(
            App("Brave", "com.brave.browser", AdaptiveIconDrawable(layer("brave-background"), layer("brave-foreground"))),
            fossify("Kamera", "camera"), fossify("Galerie", "gallery"), fossify("Uhr", "clock"), fossify("Kalender", "calendar"),
            fossify("Rechner", "math"), fossify("Notizen", "notes"), apps.first(),
            App("ToonCraft", "io.github.artcraftandroid.tooncraft", AdaptiveIconDrawable(layer("tooncraft-background"), layer("tooncraft-foreground"), layer("tooncraft-monochrome"))),
            App("ProCraft", "io.github.artcraftandroid.procraft", AdaptiveIconDrawable(ColorDrawable(0xFF0B0B0C.toInt()), layer("procraft-foreground"), layer("procraft-monochrome"))),
        )
    }

    /** Six of them, for the tests which count and move. */
    val few by lazy { listOf("LocalSend", "Kamera", "Rechner", "Brave", "ToonCraft", "Uhr").map { label -> standard.first { it.label == label } } }

    /** Every kind of icon an app can bring. */
    enum class Kind { ROUND, SQUARE, ROUNDED, CLEAR }

    fun old(kind: Kind, label: String, color: Int): Drawable {
        val picture = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        when (kind) {
            Kind.ROUND -> canvas.drawCircle(96f, 96f, 88f, paint)
            Kind.SQUARE -> canvas.drawColor(color)
            Kind.ROUNDED -> canvas.drawRoundRect(12f, 12f, 180f, 180f, 30f, 30f, paint)
            Kind.CLEAR -> Unit
        }
        if (kind != Kind.CLEAR) paint.color = Color.WHITE
        paint.textSize = 104f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(label.take(1), 96f, 133f, paint)
        return BitmapDrawable(context.resources, picture)
    }

    fun tile(app: App, name: String = app.packageName, icon: Drawable = app.icon) = StartTile(app.packageName, app.label, maker.of(name, icon))

    fun page(label: String) = "https://${label.lowercase()}.example.org".let { StartTile(it, label, maker.of(it, letterPicture(context.resources, label, it))) }

    val tiles by lazy { apps.map { tile(it) } }
    val standardTiles by lazy { standard.map { tile(it) } }
    val fewTiles by lazy { few.map { tile(it) } }
    /** As a notification shows its app: LocalSend, or one for messages of the school. */
    fun noticeApp(name: String) = if (name.endsWith("files")) NoticeApp("LocalSend", tiles.first().icon) else NoticeApp("Schulnachrichten", messages.icon)
    private val messages by lazy { tile(App("Schulnachrichten", "org.example.chat", old(Kind.SQUARE, "S", 0xFF3B78E7.toInt()))) }
    val pages by lazy { listOf("Schulwebsite", "LernSax").map(::page) }

    /** One app of each old kind. */
    val oldTiles = Kind.entries.mapIndexed { at, kind ->
        val label = "Old ${kind.name.lowercase()}"
        tile(App(label, "org.example.$at", old(kind, label, listOf(0xFF3B78E7, 0xFF2E7D32, 0xFF6557D2, 0xFFB3261E)[at].toInt())))
    }
}

/** As if somebody had put everything on the start screen: three apps in the row at the bottom, the first ones in their order. */
/** With what the bar at the top says. */
fun StartState.arranged(first: Int = apps.size): StartState {
    val dock = apps.take(3)
    val rest = apps.take(first) + (apps.drop(first) + bookmarks).sortedBy { it.label }
    return copy(
        bar = true, time = "09:41", date = "Montag, 28. Dezember", canBeDark = true,
        controls = ControlsState(sound = 6, brightness = 0.7f, rotates = true, wifi = ControlsState.Wifi.INTERNET, battery = 82),
        home = HomeLayout(dock.map { it.id }, listOf((rest - dock.toSet()).map { HomeEntry.Item(it.id) }).filter { it.isNotEmpty() }),
    )
}
