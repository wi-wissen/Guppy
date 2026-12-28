package io.github.wi_wissen.goldfish.store

import android.util.AtomicFile
import io.github.wi_wissen.goldfish.apps.StandardApps
import io.github.wi_wissen.goldfish.classroom.DeviceKey
import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.ConfigModel
import io.github.wi_wissen.goldfish.config.DesktopConfig
import io.github.wi_wissen.goldfish.config.DeviceConfig
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.config.NetdrivesConfig
import io.github.wi_wissen.goldfish.config.NetworkConfig
import io.github.wi_wissen.goldfish.config.fingerprint
import io.github.wi_wissen.goldfish.config.toJson
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.GeneralSecurityException

/** What the start screen, the reset and the policies need. Without passwords except [network]. */
class DeviceSettings(
    val device: DeviceConfig,
    val android: AndroidConfig,
    val network: NetworkConfig?,
    val desktop: DesktopConfig?,
    val netdrives: NetdrivesConfig? = null,
)

/** A start screen that an admin has arranged on this tablet. */
enum class Arranged(internal val fileName: String) {
    IN_FORCE("home.arranged"),

    /** Not finished: the classroom or a restart came in between. */
    DRAFT("home.draft"),
}

/**
 * The configuration in force. Every file is encrypted, the wallpaper is a plain picture and the
 * admin password exists only as a hash.
 */
class ConfigStore(private val dir: File, private val box: SecretBox) {
    private val lock = Any()
    private var cached: DeviceSettings? = null

    val wallpaper: File get() = File(dir, "wallpaper")
    private val passwordFile get() = AtomicFile(File(dir, "admin.hash"))

    /** Replaces the whole configuration. [files] must not contain `admin.json`. */
    fun replace(files: Map<ConfigFile, ByteArray>, wallpaperSource: File?, passwordHash: String) {
        require(ConfigFile.ADMIN !in files) { "the admin password is stored as a hash only" }
        synchronized(lock) {
            dir.mkdirs()
            cached = null
            ConfigFile.entries.forEach { file ->
                val target = AtomicFile(sealedFile(file))
                val content = files[file]
                if (content == null) target.delete() else target.write(box.seal(content))
            }
            if (wallpaperSource == null) {
                wallpaper.delete()
            } else {
                val temporary = File(dir, "wallpaper.new")
                wallpaperSource.copyTo(temporary, overwrite = true)
                if (!temporary.renameTo(wallpaper)) throw IOException("wallpaper not replaced")
            }
            passwordFile.write(passwordHash.toByteArray())
            Arranged.entries.forEach { AtomicFile(arrangedFile(it)).delete() }
        }
    }

    /** The SSH key with which this tablet proves who it is. Made once. */
    fun deviceKey(): DeviceKey = synchronized(lock) {
        val file = AtomicFile(File(dir, "device-key.sealed"))
        val stored = file.readOrNull()?.let { runCatching { DeviceKey(box.open(it)) }.getOrNull() }
        stored ?: DeviceKey.generate().also {
            dir.mkdirs()
            file.write(box.seal(it.seed))
        }
    }

    /** Something small that must not lie readable on the tablet. */
    fun secret(name: String): ByteArray? = synchronized(lock) {
        val sealed = AtomicFile(File(dir, "$name.secret")).readOrNull() ?: return null
        try {
            box.open(sealed)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    fun putSecret(name: String, content: ByteArray) = synchronized(lock) {
        dir.mkdirs()
        AtomicFile(File(dir, "$name.secret")).write(box.seal(content))
    }

    /**
     * Changed settings of the school server, already checked. The wallpaper goes with desktop.json. A null
     * [passwordHash] leaves the admin password as it is.
     */
    fun take(files: Map<ConfigFile, ByteArray>, picture: ByteArray?, passwordHash: String?) = synchronized(lock) {
        if (passwordHash != null) passwordFile.write(passwordHash.toByteArray())
        files.filterKeys { it != ConfigFile.ADMIN }.forEach { (file, content) -> put(file, content) }
        if (ConfigFile.DESKTOP in files) {
            if (picture == null) wallpaper.delete() else AtomicFile(wallpaper).write(picture)
        }
    }

    fun clear() = synchronized(lock) {
        cached = null
        dir.deleteRecursively()
    }

    fun passwordHash(): String? = synchronized(lock) { passwordFile.readOrNull()?.decodeToString() }

    /** The content of one file. Never show or log it. */
    internal fun raw(file: ConfigFile): ByteArray? = synchronized(lock) {
        val sealed = AtomicFile(sealedFile(file)).readOrNull() ?: return null
        try {
            box.open(sealed)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    /** Replaces one file that was already checked. */
    internal fun put(file: ConfigFile, content: ByteArray) = synchronized(lock) {
        require(file != ConfigFile.ADMIN)
        AtomicFile(sealedFile(file)).write(box.seal(content))
        cached = null
    }

    fun remove(file: ConfigFile) = synchronized(lock) {
        AtomicFile(sealedFile(file)).delete()
        cached = null
    }

    /** One checked file, null when it is missing or damaged. */
    fun model(file: ConfigFile): ConfigModel? = synchronized(lock) {
        val sealed = AtomicFile(sealedFile(file)).readOrNull() ?: return null
        try {
            GoldfishConfig.parse(file, box.open(sealed)).getOrNull()
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /**
     * Null while the tablet is not set up, and if a stored file cannot be read: with defaults in
     * its place the tablet would quietly lose a protection.
     */
    fun settings(): DeviceSettings? = synchronized(lock) {
        cached ?: run {
            val used = listOf(ConfigFile.DEVICE, ConfigFile.ANDROID, ConfigFile.NETWORK, ConfigFile.DESKTOP, ConfigFile.NETDRIVES)
            if (used.any { sealedFile(it).isFile && model(it) == null }) return null
            val device = model(ConfigFile.DEVICE) as? DeviceConfig ?: return null
            DeviceSettings(
                device = device,
                android = androidConfig().copy(home = arranged(Arranged.IN_FORCE) ?: schoolStart()),
                network = model(ConfigFile.NETWORK) as? NetworkConfig,
                desktop = model(ConfigFile.DESKTOP) as? DesktopConfig,
                netdrives = model(ConfigFile.NETDRIVES) as? NetdrivesConfig,
            ).also { cached = it }
        }
    }

    private fun androidConfig() = StandardApps.resolve(model(ConfigFile.ANDROID) as? AndroidConfig ?: AndroidConfig())
    private fun installs() = androidConfig().apps.map { it.packageName }

    /** What the tablet shows without an arrangement by hand. */
    fun schoolStart(): HomeLayout? = schoolHome()?.withNew(installs())

    /** The start screen as the school wants it, also where an admin has arranged this tablet by hand. */
    fun schoolHome(): HomeLayout? = (model(ConfigFile.ANDROID) as? AndroidConfig)?.home

    /** Null: not by hand, or the school has changed its own start screen since. A new date of the same file is no change. */
    fun arranged(which: Arranged): HomeLayout? = synchronized(lock) {
        if (sealedFile(ConfigFile.ANDROID).isFile && model(ConfigFile.ANDROID) == null) return null // damaged is not changed
        val file = AtomicFile(arrangedFile(which))
        val sealed = file.readOrNull() ?: return null
        val (first, home) = try {
            val text = box.open(sealed).decodeToString()
            text.substringBefore('\n') to GoldfishConfig.parse(ConfigFile.ANDROID, text.substringAfter('\n').toByteArray()).getOrNull()
        } catch (_: GeneralSecurityException) {
            return null
        }
        val words = first.split(' ')
        // Behind the print stands what the school had installed then: what the admin took away of it does not come back.
        if (words[0] == schoolPrint()) return (home as? AndroidConfig)?.home?.withNew(installs() - words.drop(1).toSet())
        file.delete()
        null
    }

    /** Null takes the hand-made one away. False: [home] is nothing a tablet may have, so nothing was changed. */
    fun arrange(which: Arranged, home: HomeLayout?): Boolean = synchronized(lock) {
        val file = AtomicFile(arrangedFile(which))
        if (home == null) {
            file.delete()
        } else {
            val json = "{ \"version\": 1, \"home\": ${home.toJson()} }".toByteArray()
            if ((GoldfishConfig.parse(ConfigFile.ANDROID, json).getOrNull() as? AndroidConfig)?.home != home) return false
            dir.mkdirs()
            file.write(box.seal("${(listOf(schoolPrint()) + installs()).joinToString(" ")}\n".toByteArray() + json))
        }
        cached = null
        true
    }

    private fun schoolPrint() = schoolHome()?.fingerprint ?: "none"

    private fun arrangedFile(which: Arranged) = File(dir, which.fileName)

    private fun sealedFile(file: ConfigFile) = File(dir, file.fileName + ".sealed")
}

internal fun AtomicFile.write(content: ByteArray) {
    val stream = startWrite()
    try {
        stream.write(content)
        finishWrite(stream)
    } catch (e: IOException) {
        failWrite(stream)
        throw e
    }
}

internal fun AtomicFile.readOrNull(): ByteArray? = try {
    openRead().use(InputStream::readBytes)
} catch (_: IOException) {
    null
}
