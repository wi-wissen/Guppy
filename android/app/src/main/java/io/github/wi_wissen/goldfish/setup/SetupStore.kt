package io.github.wi_wissen.goldfish.setup

import android.util.AtomicFile
import io.github.wi_wissen.goldfish.config.AdminConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.ConfigResult
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.config.Problem
import io.github.wi_wissen.goldfish.config.ProblemCode
import io.github.wi_wissen.goldfish.config.Wallpaper
import io.github.wi_wissen.goldfish.store.SecretBox
import io.github.wi_wissen.goldfish.store.readOrNull
import io.github.wi_wissen.goldfish.store.write
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.GeneralSecurityException

/**
 * Files that arrived over USB and wait for the finish. They are encrypted, because `admin.json`
 * still holds the password in clear text. The wallpaper is not secret and too large for that.
 */
class SetupStore(private val dir: File, private val box: SecretBox) {

    @Synchronized
    fun write(name: String, content: InputStream) {
        dir.mkdirs()
        if (name == WALLPAPER) {
            val temporary = File(dir, "$WALLPAPER.new")
            temporary.outputStream().use { content.copyLimited(it, GoldfishConfig.MAX_WALLPAPER_BYTES + 1L) }
            if (!temporary.renameTo(wallpaperFile)) throw IOException("not stored")
        } else {
            val file = requireNotNull(ConfigFile.of(name)) { "unknown file" }
            // One byte more than allowed, so that the check afterwards reports the size.
            val buffer = java.io.ByteArrayOutputStream()
            content.copyLimited(buffer, GoldfishConfig.MAX_JSON_BYTES + 1L)
            AtomicFile(sealed(file)).write(box.seal(buffer.toByteArray()))
        }
    }

    val wallpaperFile: File get() = File(dir, WALLPAPER)

    @Synchronized
    fun files(): Map<ConfigFile, ByteArray> = ConfigFile.entries.mapNotNull { file ->
        val sealed = AtomicFile(sealed(file)).readOrNull() ?: return@mapNotNull null
        try {
            file to box.open(sealed)
        } catch (_: GeneralSecurityException) {
            null // the key is gone: the file counts as not sent
        }
    }.toMap()

    @Synchronized
    fun wallpaper(): Wallpaper? = wallpaperFile.takeIf(File::isFile)?.let { file ->
        val head = ByteArray(32)
        val length = file.inputStream().use { it.read(head) }.coerceAtLeast(0)
        Wallpaper(file.length(), head.copyOf(length))
    }

    /** Every staged file with its problems. */
    fun problems(): Map<String, List<Problem>> = buildMap {
        files().forEach { (file, content) -> put(file.fileName, problemsOf(file, content)) }
        wallpaper()?.let { put(WALLPAPER, GoldfishConfig.checkWallpaper(it)) }
    }

    /** The installer has begun to send files. */
    fun hasFiles(): Boolean = !dir.list().isNullOrEmpty()

    @Synchronized
    fun clear() {
        dir.deleteRecursively()
    }

    private fun sealed(file: ConfigFile) = File(dir, file.fileName + ".sealed")

    private fun InputStream.copyLimited(target: java.io.OutputStream, limit: Long) {
        val buffer = ByteArray(64 * 1024)
        var left = limit
        while (left > 0) {
            val count = read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (count < 0) return
            target.write(buffer, 0, count)
            left -= count
        }
    }

    companion object {
        const val WALLPAPER = "wallpaper"

        fun accepts(name: String): Boolean = name == WALLPAPER || ConfigFile.of(name) != null

        fun problemsOf(file: ConfigFile, content: ByteArray): List<Problem> =
            when (val result = GoldfishConfig.parse(file, content)) {
                is ConfigResult.Invalid -> result.problems
                is ConfigResult.Ok -> if (result.value is AdminConfig.Hashes) listOf(hashProblem()) else emptyList()
            }

        /** A crypt(3) hash of Goldfish OS cannot be checked on Android. */
        fun hashProblem() = Problem(
            file = ConfigFile.ADMIN.fileName,
            line = 0,
            code = ProblemCode.VALUE,
            en = "Guppy needs the admin password itself, not a hash. The tablet stores only its own hash of it.",
            de = "Guppy braucht das Admin-Passwort selbst, keinen Hash. Das Tablet speichert davon nur einen eigenen Hash.",
        )
    }
}
