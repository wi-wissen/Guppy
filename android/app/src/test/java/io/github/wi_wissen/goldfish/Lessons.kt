package io.github.wi_wissen.goldfish

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import io.github.wi_wissen.goldfish.classroom.Frame

/** What is on the screens in the pictures of the classroom: invented lessons, drawn here. */
object Lessons {
    private const val INK = 0xFF1B2B4B.toInt()
    private const val PALE = 0xFF5A6780.toInt()
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    /** On the tablet of a pupil: a worksheet with a drawing and gaps, half of them filled in. */
    fun worksheet(): Frame = draw(1280, 800, Color.WHITE) {
        drawRect(0f, 0f, 1280f, 88f, fill(0xFF3B78E7.toInt()))
        text("Der Wasserkreislauf", 48f, 57f, 34f, Color.WHITE, medium)
        text("Sachunterricht, Klasse 4", 1232f, 56f, 24f, Color.WHITE, align = Paint.Align.RIGHT)

        landscape(RectF(48f, 124f, 648f, 584f))

        text("Setze die Wörter ein:", 696f, 160f, 28f, INK, medium)
        val lines = listOf(
            Triple("1", "Die Sonne erwärmt das Meer.", null),
            Triple("2", "Wasser steigt als", "Dampf"),
            Triple("3", "In der Höhe entsteht eine", "Wolke"),
            Triple("4", "Es fällt", ""),
            Triple("5", "Im Fluss fließt es zurück ins", ""),
        )
        lines.forEachIndexed { at, (number, words, gap) ->
            val y = 224f + at * 76f
            number(number, 712f, y - 9f)
            text(words, 744f, y, 25f, INK)
            if (gap == null) return@forEachIndexed
            val from = 744f + brush(INK, 25f).measureText("$words ")
            drawRect(from, y + 6f, from + 124f, y + 8f, fill(PALE))
            if (gap.isNotEmpty()) text(gap, from + 62f, y, 25f, 0xFF2F62C9.toInt(), medium, Paint.Align.CENTER)
        }

        var x = 48f
        for ((word, used) in listOf("Dampf" to true, "Wolke" to true, "Regen" to false, "Meer" to false)) {
            val width = brush(INK, 25f, medium).measureText(word) + 56f
            drawRoundRect(x, 632f, x + width, 688f, 28f, 28f, fill(if (used) 0xFFEDF0F6.toInt() else 0xFFFFE3B0.toInt()))
            text(word, x + width / 2, 669f, 25f, if (used) 0xFF6B7890.toInt() else INK, medium, Paint.Align.CENTER)
            x += width + 20f
        }
        text("2 von 4 Lücken gefüllt", 48f, 744f, 22f, PALE)
        drawRoundRect(1032f, 704f, 1232f, 764f, 30f, 30f, fill(INK))
        text("Prüfen", 1132f, 743f, 25f, Color.WHITE, medium, Paint.Align.CENTER)
    }

    /** On the screen of a teacher: a slide. */
    fun slide(): Frame = draw(1280, 800, 0xFFFFFBF2.toInt()) {
        drawRect(0f, 0f, 24f, 800f, fill(0xFFF5821F.toInt()))
        text("Brüche addieren", 88f, 130f, 68f, INK, medium)
        text("Gleicher Nenner: nur die Zähler zusammenzählen", 88f, 194f, 34f, PALE)
        val blue = 0xFF3B78E7.toInt()
        val orange = 0xFFF5821F.toInt()
        cake(240f, 400f, listOf(blue))
        cake(640f, 400f, listOf(orange, orange))
        cake(1040f, 400f, listOf(blue, orange, orange))
        text("+", 440f, 426f, 84f, INK, medium, Paint.Align.CENTER)
        text("=", 840f, 426f, 84f, INK, medium, Paint.Align.CENTER)
        fraction("1", "4", 240f)
        fraction("2", "4", 640f)
        fraction("3", "4", 1040f)
    }

    /** Physics or astronomy: the planets in their order. */
    fun planets(): Frame = draw(1280, 800, 0xFF101A33.toInt()) {
        text("Unser Sonnensystem", 64f, 104f, 56f, Color.WHITE, medium)
        text("Tippe auf einen Planeten", 64f, 156f, 32f, 0xFFAEBBD6.toInt())
        val chance = java.util.Random(4) // the same stars every time
        repeat(70) { drawCircle(chance.nextFloat() * 1280, chance.nextFloat() * 800, 1.5f + chance.nextInt(3), fill(0x55FFFFFF)) }
        drawCircle(-90f, 440f, 250f, fill(0xFFFFB000.toInt()))
        val planets = listOf(
            Triple("Merkur", 20f, 0xFFA9A9A9), Triple("Venus", 32f, 0xFFE6B566), Triple("Erde", 34f, 0xFF4A90D9), Triple("Mars", 26f, 0xFFD1603D),
            Triple("Jupiter", 82f, 0xFFD9A877), Triple("Saturn", 64f, 0xFFE3C98B), Triple("Uranus", 46f, 0xFF8FD3DC), Triple("Neptun", 44f, 0xFF4F6FD8),
        )
        var x = 210f
        planets.forEachIndexed { at, (name, size, color) ->
            x += size
            drawCircle(x, 440f, size, fill(color.toInt()))
            if (name == "Saturn") drawOval(RectF(x - 104f, 422f, x + 104f, 458f), line(0xFFC9AE72.toInt(), 8f))
            if (name == "Erde") drawCircle(x, 440f, size + 12f, line(Color.WHITE, 5f))
            text(name, x, if (at % 2 == 0) 590f else 640f, 30f, Color.WHITE, align = Paint.Align.CENTER)
            x += size + if (name == "Saturn" || name == "Jupiter") 58f else 44f
        }
    }

    /** A card with a word in English. */
    fun vocabulary(): Frame = draw(1280, 800, 0xFFEAF4EF.toInt()) {
        text("Englisch · Unit 3", 64f, 96f, 44f, INK, medium)
        text("7 / 12", 1216f, 96f, 44f, PALE, medium, Paint.Align.RIGHT)
        drawRoundRect(64f, 128f, 1216f, 144f, 8f, 8f, fill(0xFFCADDD3.toInt()))
        drawRoundRect(64f, 128f, 736f, 144f, 8f, 8f, fill(0xFF2E7D32.toInt()))
        drawRoundRect(240f, 200f, 1040f, 560f, 40f, 40f, fill(Color.WHITE))
        text("the lighthouse", 640f, 350f, 88f, INK, medium, Paint.Align.CENTER)
        drawLine(400f, 402f, 880f, 402f, line(0xFFCADDD3.toInt(), 5f))
        text("der Leuchtturm", 640f, 490f, 64f, 0xFF2E7D32.toInt(), align = Paint.Align.CENTER)
        button("Noch einmal", 240f, 620f, 610f, 0xFFFFE3B0.toInt(), INK)
        button("Gewusst", 670f, 620f, 1040f, 0xFF2E7D32.toInt(), Color.WHITE)
    }

    /** Mathematics: two straight lines in a system of coordinates. */
    fun graph(): Frame = draw(1280, 800, Color.WHITE) {
        for (at in 1..12) {
            drawLine(40f + at * 60f, 40f, 40f + at * 60f, 760f, line(0xFFE1E6EF.toInt(), 3f))
            drawLine(40f, 40f + (at - 1) * 60f + 30f, 820f, 40f + (at - 1) * 60f + 30f, line(0xFFE1E6EF.toInt(), 3f))
        }
        drawLine(40f, 550f, 820f, 550f, line(INK, 6f))
        drawLine(220f, 40f, 220f, 760f, line(INK, 6f))
        drawLine(70f, 700f, 700f, 70f, line(0xFF3B78E7.toInt(), 10f))
        drawLine(100f, 70f, 760f, 730f, line(0xFFC2410C.toInt(), 10f))
        drawCircle(400f, 370f, 17f, fill(INK))
        text("S", 432f, 384f, 44f, INK, medium)
        text("Schnittpunkt", 870f, 120f, 54f, INK, medium)
        drawCircle(890f, 214f, 16f, fill(0xFF3B78E7.toInt()))
        text("y = x", 926f, 230f, 46f, INK)
        drawCircle(890f, 304f, 16f, fill(0xFFC2410C.toInt()))
        text("y = 6 − x", 926f, 320f, 46f, INK)
        drawRoundRect(870f, 380f, 1230f, 500f, 24f, 24f, fill(0xFFEDF0F6.toInt()))
        text("S (3 | 3)", 1050f, 456f, 48f, INK, medium, Paint.Align.CENTER)
    }

    /** German: a story that is being written. */
    fun story(): Frame = draw(1280, 800, 0xFFDDE3EE.toInt()) {
        drawRect(0f, 0f, 1280f, 84f, fill(0xFF6557D2.toInt()))
        text("Mein Aufsatz", 48f, 56f, 40f, Color.WHITE, medium)
        text("132 Wörter", 1232f, 55f, 34f, Color.WHITE, align = Paint.Align.RIGHT)
        drawRect(160f, 128f, 1120f, 800f, fill(Color.WHITE))
        text("Die Nacht im Baumhaus", 228f, 226f, 58f, INK, medium)
        val lines = listOf(
            "Es war schon dunkel, als wir die Leiter", "hochkletterten. Oben roch es nach Holz", "und Regen. Plötzlich knackte es unter uns.",
            "„Hast du das gehört?“, flüsterte ich.", "Wir hielten den Atem an und",
        )
        lines.forEachIndexed { at, words -> text(words, 228f, 322f + at * 76f, 42f, INK) }
        val end = 236f + brush(INK, 42f).measureText(lines.last())
        drawRect(end, 588f, end + 5f, 638f, fill(0xFF6557D2.toInt()))
    }

    private fun draw(width: Int, height: Int, ground: Int, paint: Canvas.() -> Unit): Frame {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply { drawColor(ground) }.paint()
        return Frame(IntArray(width * height).also { bitmap.getPixels(it, 0, width, 0, 0, width, height) }, width, height)
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private fun line(color: Int, width: Float) = fill(color).apply { style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND }
    private fun brush(color: Int, size: Float, face: Typeface = Typeface.SANS_SERIF) = fill(color).apply { textSize = size; typeface = face }

    private fun Canvas.text(text: String, x: Float, y: Float, size: Float, color: Int, face: Typeface = Typeface.SANS_SERIF, align: Paint.Align = Paint.Align.LEFT) =
        drawText(text, x, y, brush(color, size, face).apply { textAlign = align })

    private fun Canvas.button(text: String, left: Float, top: Float, right: Float, ground: Int, ink: Int) {
        drawRoundRect(left, top, right, top + 104f, 52f, 52f, fill(ground))
        text(text, (left + right) / 2, top + 68f, 44f, ink, medium, Paint.Align.CENTER)
    }

    private fun Canvas.number(text: String, x: Float, y: Float) {
        drawCircle(x, y, 17f, fill(INK))
        text(text, x, y + 7f, 20f, Color.WHITE, medium, Paint.Align.CENTER)
    }

    /** Sun, sea, a cloud over the mountains with rain, and a river back to the sea. */
    private fun Canvas.landscape(at: RectF) {
        save()
        clipPath(Path().apply { addRoundRect(at, 24f, 24f, Path.Direction.CW) })
        translate(at.left, at.top)
        drawRect(0f, 0f, 600f, 460f, fill(0xFFD9ECFB.toInt()))
        drawCircle(96f, 92f, 46f, fill(0xFFFFB000.toInt()))
        for (ray in 0 until 12) {
            save()
            rotate(ray * 30f, 96f, 92f)
            drawLine(96f, 28f, 96f, 12f, line(0xFFFFB000.toInt(), 6f))
            restore()
        }
        drawPath(shape(300f, 460f, 420f, 210f, 490f, 300f, 566f, 224f, 700f, 460f), fill(0xFF8FA08F.toInt()))
        drawPath(shape(200f, 460f, 330f, 360f, 480f, 330f, 600f, 340f, 600f, 460f), fill(0xFF6FA86B.toInt()))
        drawRect(0f, 366f, 262f, 460f, fill(0xFF3F8FD2.toInt()))
        for (wave in 0 until 4) drawArc(16f + wave * 58f, 384f, 62f + wave * 58f, 408f, 200f, 140f, false, line(0xFF9CCBF0.toInt(), 4f))
        val river = Path().apply { moveTo(500f, 334f); cubicTo(440f, 372f, 420f, 380f, 350f, 392f); cubicTo(310f, 398f, 290f, 404f, 236f, 410f) }
        drawPath(river, line(0xFF3F8FD2.toInt(), 16f))
        for ((x, y, r) in listOf(Triple(392f, 118f, 36f), Triple(440f, 96f, 48f), Triple(494f, 112f, 38f))) drawCircle(x, y, r, fill(Color.WHITE))
        drawRoundRect(358f, 112f, 530f, 154f, 21f, 21f, fill(Color.WHITE))
        for (drop in 0 until 6) drawLine(384f + drop * 25f, 172f + drop % 2 * 16f, 378f + drop * 25f, 192f + drop % 2 * 16f, line(0xFF3F8FD2.toInt(), 5f))
        for (x in listOf(110f, 160f, 210f)) {
            drawLine(x, 340f, x, 262f, line(0xFF5B8DB8.toInt(), 5f))
            drawPath(Path().apply { moveTo(x - 12f, 276f); lineTo(x, 260f); lineTo(x + 12f, 276f) }, line(0xFF5B8DB8.toInt(), 5f))
        }
        number("1", 202f, 60f)
        number("2", 248f, 300f)
        number("3", 440f, 98f)
        number("4", 538f, 184f)
        number("5", 372f, 420f)
        restore()
    }

    private fun shape(vararg points: Float) = Path().apply {
        moveTo(points[0], points[1])
        for (at in 2 until points.size step 2) lineTo(points[at], points[at + 1])
        close()
    }

    /** A cake in four pieces, of which [pieces] are coloured. */
    private fun Canvas.cake(x: Float, y: Float, pieces: List<Int>) {
        val around = RectF(x - 130f, y - 130f, x + 130f, y + 130f)
        drawOval(around, fill(Color.WHITE))
        pieces.forEachIndexed { at, color -> drawArc(around, -90f + at * 90f, 90f, true, fill(color)) }
        drawOval(around, line(INK, 5f))
        drawLine(x - 130f, y, x + 130f, y, line(INK, 5f))
        drawLine(x, y - 130f, x, y + 130f, line(INK, 5f))
    }

    private fun Canvas.fraction(above: String, below: String, x: Float) {
        text(above, x, 640f, 72f, INK, medium, Paint.Align.CENTER)
        drawLine(x - 40f, 662f, x + 40f, 662f, line(INK, 6f))
        text(below, x, 736f, 72f, INK, medium, Paint.Align.CENTER)
    }
}
