package io.github.wi_wissen.goldfish.notices

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Two short notes. They follow the volume pupils can set, the one of media, and are silent when that is off. */
object NoticeSound {
    private const val RATE = 22_050
    private const val NOTE_MS = 160
    private val NOTES = listOf(880.0, 1174.7)

    internal val samples: ShortArray by lazy {
        val length = RATE * NOTE_MS / 1000
        ShortArray(NOTES.size * length) { at ->
            val time = (at % length).toDouble() / RATE
            val rise = minOf(1.0, time * 200) // without it the beginning clicks
            (sin(2 * PI * NOTES[at / length] * time) * exp(-time * 18) * rise * 9_000).toInt().toShort()
        }
    }

    suspend fun play() = withContext(Dispatchers.IO) {
        try {
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build()
            try {
                track.write(samples, 0, samples.size)
                track.play()
                delay(NOTES.size * NOTE_MS + 200L)
            } finally {
                track.release()
            }
        } catch (e: RuntimeException) {
            Log.w("Guppy", "no sound: ${e.javaClass.simpleName}")
        }
    }
}
