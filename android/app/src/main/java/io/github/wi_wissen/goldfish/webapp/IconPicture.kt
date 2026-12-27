package io.github.wi_wissen.goldfish.webapp

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.RemoteException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import kotlin.coroutines.resume

/** Pictures of websites: squares as the website offers them. Their shape among the apps comes later. */
object IconPicture {
    /** As large as fits into one message between processes. */
    const val SIZE = 384

    /** Smaller ones would only be a blur. */
    private const val MIN = 48
    private const val MAX = 4096
    private const val ROUND = 0.28f
    private val COLOURS = intArrayOf(0xFF1B6E8C.toInt(), 0xFF3D5A98.toInt(), 0xFF6B4C9A.toInt(), 0xFF9A3F6B.toInt(), 0xFFA8481C.toInt(), 0xFF7A5400.toInt(), 0xFF3F6F2A.toInt(), 0xFF1E7463.toInt())

    /** Null for what is no usable picture. Runs in [IconDecoder] only. */
    fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val (width, height) = bounds.outWidth to bounds.outHeight
        if (minOf(width, height) < MIN || maxOf(width, height) > MAX) return null
        var sample = 1
        while (minOf(width, height) / (sample * 2) >= SIZE) sample *= 2
        val picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val scale = SIZE.toFloat() / maxOf(picture.width, picture.height)
        val (w, h) = picture.width * scale to picture.height * scale
        return square { canvas ->
            val place = RectF((SIZE - w) / 2, (SIZE - h) / 2, (SIZE + w) / 2, (SIZE + h) / 2)
            canvas.drawBitmap(picture, null, place, Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }

    /** The first letter on the website's colour, or on one that stays the same for the same website. */
    fun letter(name: String, key: String, color: Int? = null): Bitmap = square { canvas ->
        val ground = color ?: COLOURS[Math.floorMod(key.hashCode(), COLOURS.size)]
        canvas.drawColor(ground)
        val at = name.codePoints().filter(Character::isLetterOrDigit).findFirst()
        val text = if (at.isPresent) String(Character.toChars(at.asInt)).uppercase() else "·"
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = if (isLight(ground)) 0xFF0F1829.toInt() else Color.WHITE
            textSize = SIZE * 0.56f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        canvas.drawText(text, SIZE / 2f, SIZE / 2f - (paint.ascent() + paint.descent()) / 2, paint)
    }

    /** Whether dark signs can be read better on [color]. */
    fun isLight(color: Int): Boolean = Color.luminance(color) > 0.36f

    /** On white where the picture is clear, with round corners. */
    fun rounded(picture: Bitmap): Bitmap {
        val content = square { canvas ->
            canvas.drawColor(Color.WHITE)
            // A picture with clear corners is a sign of its own and gets some room.
            val room = if (Color.alpha(picture.getPixel(0, 0)) < 128) SIZE * 0.14f else 0f
            canvas.drawBitmap(picture, null, RectF(room, room, SIZE - room, SIZE - room), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return square { canvas ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(content, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            canvas.drawRoundRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), SIZE * ROUND, SIZE * ROUND, paint)
        }
    }

    private fun square(draw: (Canvas) -> Unit): Bitmap =
        Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }
}

/**
 * Decodes pictures from the web in a process without any rights ("isolated"): a picture made to break the decoder
 * reaches neither the files of this app nor the rights of the device owner. Only pixels of a fixed number come back.
 */
class IconDecoder : Service() {
    override fun onBind(intent: Intent): IBinder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != DECODE) return super.onTransact(code, data, reply, flags)
            val picture = data.createByteArray()?.let(IconPicture::decode)
            val pixels = picture?.let { ByteBuffer.allocate(it.byteCount).also(it::copyPixelsToBuffer).array() }
            reply?.writeByteArray(pixels)
            return true
        }
    }

    companion object {
        private const val DECODE = IBinder.FIRST_CALL_TRANSACTION
        private const val WAIT_MS = 15_000L

        /** Fits into one message between processes. */
        const val MAX_BYTES = 700 * 1024

        /** Null if it is no usable picture. */
        suspend fun decode(context: Context, bytes: ByteArray): Bitmap? = withContext(Dispatchers.IO) {
            if (bytes.size > MAX_BYTES) return@withContext null
            var connection: ServiceConnection? = null
            try {
                withTimeoutOrNull(WAIT_MS) {
                    val binder = suspendCancellableCoroutine<IBinder?> { waiting ->
                        val new = object : ServiceConnection {
                            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                                if (waiting.isActive) waiting.resume(service)
                            }
                            override fun onServiceDisconnected(name: ComponentName) = Unit
                        }
                        connection = new
                        val bound = context.bindService(Intent(context, IconDecoder::class.java), new, Context.BIND_AUTO_CREATE)
                        if (!bound && waiting.isActive) waiting.resume(null)
                    }
                    binder?.let { ask(it, bytes) }
                }
            } finally {
                connection?.let { runCatching { context.unbindService(it) } }
            }
        }

        private fun ask(binder: IBinder, bytes: ByteArray): Bitmap? {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeByteArray(bytes)
                binder.transact(DECODE, data, reply, 0)
                val pixels = reply.createByteArray() ?: return null
                if (pixels.size != IconPicture.SIZE * IconPicture.SIZE * 4) return null
                return Bitmap.createBitmap(IconPicture.SIZE, IconPicture.SIZE, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(ByteBuffer.wrap(pixels)) }
            } catch (_: RemoteException) {
                return null // it has crashed over this picture
            } finally {
                data.recycle()
                reply.recycle()
            }
        }
    }
}
