package io.github.wi_wissen.goldfish.accounts

import io.github.wi_wissen.goldfish.config.ConfigFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * What a further account gets of the configuration: how the start screen looks. Never the keys of the classroom, the
 * password of the admin, the Wi-Fi or the school server.
 */
class Handout(val files: Map<ConfigFile, ByteArray>, val wallpaper: ByteArray?, val account: String, val arranged: String? = null) {
    fun write(to: OutputStream) = DataOutputStream(to).run {
        writeInt(files.size)
        files.forEach { (file, content) ->
            writeUTF(file.fileName)
            put(content)
        }
        writeBoolean(wallpaper != null)
        wallpaper?.let { put(it) }
        writeUTF(account)
        put(arranged.orEmpty().toByteArray()) // may be longer than writeUTF allows
        flush()
    }

    private fun DataOutputStream.put(content: ByteArray) {
        writeInt(content.size)
        write(content)
    }

    companion object {
        val FILES = setOf(ConfigFile.DEVICE, ConfigFile.ANDROID, ConfigFile.DESKTOP)
        private const val LIMIT = 64 shl 20

        /** Throws [IOException] if it is not complete. */
        fun read(from: InputStream): Handout = DataInputStream(from).run {
            val files = (0 until readInt()).associate {
                val name = readUTF()
                (FILES.find { it.fileName == name } ?: throw IOException("not for an account")) to take()
            }
            Handout(files, if (readBoolean()) take() else null, readUTF(), take().decodeToString().ifEmpty { null })
        }

        private fun DataInputStream.take(): ByteArray {
            val size = readInt()
            if (size !in 0..LIMIT) throw IOException("size")
            return ByteArray(size).also(::readFully)
        }
    }
}
