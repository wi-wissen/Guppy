package io.github.wi_wissen.goldfish.apps

import android.util.Log
import io.github.wi_wissen.goldfish.config.AndroidApp
import io.github.wi_wissen.goldfish.config.AppSource
import io.github.wi_wissen.goldfish.store.DeviceSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.random.Random

enum class AppResult {
    CURRENT, UPDATED, CHECKING, LOADING, INSTALLING,

    /** The APK or the installed app carries another signature than `android.json` demands. */
    WRONG_SIGNER, WRONG_PACKAGE, DAMAGED, OLDER,

    /** The APK has code only for other processors. */
    WRONG_PROCESSOR,
    NOT_FOUND, NO_CONNECTION, REFUSED, NO_SERVER;

    val busy: Boolean get() = this == CHECKING || this == LOADING || this == INSTALLING
    val ok: Boolean get() = this == CURRENT || this == UPDATED || busy
}

data class UpdateState(val running: Boolean = false, val results: Map<String, AppResult> = emptyMap())

/** Installs and updates the listed apps and Guppy itself, silently and only with the right signature. */
class AppUpdater(
    private val packages: Packages,
    private val downloads: Downloads,
    private val network: NetworkGate,
    private val cache: File,
    private val settings: () -> DeviceSettings?,
    private val ownPackage: String,
    private val ownVersion: Long,
    private val updateBase: String,
    private val fdroid: FDroid = FDroid(downloads, android.os.Build.SUPPORTED_ABIS.toList()),
    private val random: Random = Random.Default,
    /** What the school server says for this room; null: device.json decides. */
    private val channel: () -> String? = { null },
    /** An app is there that was not there before, or a new version of it. */
    private val onInstalled: () -> Unit = {},
    private val abis: List<String> = android.os.Build.SUPPORTED_ABIS.toList(),
) {
    private val progress = MutableStateFlow(UpdateState())
    val status: StateFlow<UpdateState> = progress.asStateFlow()
    private val single = Mutex()
    private val etags = File(cache, "etags.json")

    /** After switching on every tablet waits for another while, so that they do not all load at once. */
    suspend fun runAtStart(immediately: Boolean) {
        if (!immediately) delay(random.nextLong(MAX_WAIT_MS))
        network.await()
        run()
    }

    /** Checks everything now. Does nothing while a check is already running. */
    suspend fun run() {
        if (!single.tryLock()) return
        try {
            val settings = settings() ?: return
            progress.value = UpdateState(running = true)
            cache.listFiles { file -> file.name.endsWith(".apk") }?.forEach(File::delete)
            settings.android.apps.forEach { app -> guarded(app.packageName) { update(app) } }
            // Last, because Android ends this app when it is replaced.
            guarded(ownPackage) { updateSelf(channel() ?: if (settings.device.updates == "testing") "testing" else "stable") }
        } finally {
            progress.update { it.copy(running = false) }
            single.unlock()
        }
    }

    private suspend fun guarded(name: String, action: suspend () -> AppResult) {
        report(name, AppResult.CHECKING)
        val result = try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: InstallException) {
            AppResult.REFUSED
        } catch (e: HttpStatusException) {
            if (e.status == 404 || e.status == 410) AppResult.NOT_FOUND else AppResult.NO_CONNECTION
        } catch (_: IOException) {
            AppResult.NO_CONNECTION
        } catch (e: RuntimeException) {
            Log.w("Guppy", "update failed: ${e.javaClass.simpleName}")
            AppResult.REFUSED
        }
        if (!result.ok) Log.w("Guppy", "update of $name: $result")
        report(name, result)
    }

    private suspend fun update(app: AndroidApp): AppResult {
        val installed = packages.installed(app.packageName)
        val signer = app.signer
        if (installed != null && signer != null && signer !in installed.signers) return AppResult.WRONG_SIGNER
        return when (val source = app.source) {
            AppSource.SchoolServer -> AppResult.NO_SERVER
            AppSource.FDroid -> {
                val found = fdroid.find(app.packageName, installed?.versionCode)
                    ?: return if (installed == null) AppResult.NOT_FOUND else AppResult.CURRENT
                loadAndInstall(app.packageName, found.url, signer, installed, null).first
            }
            is AppSource.Https -> {
                // A file for other processors stays wrong until it changes, so it is not loaded at every start.
                val name = if (installed == null) app.packageName + UNFIT else app.packageName
                val known = etag(name, source.url)
                val (result, mark) = loadAndInstall(app.packageName, source.url, signer, installed, known)
                if (mark != null && result.ok) storeEtag(app.packageName, source.url, mark)
                if (mark != null && result == AppResult.WRONG_PROCESSOR && installed == null) storeEtag(name, source.url, mark)
                if (known != null && installed == null && result == AppResult.CURRENT) AppResult.WRONG_PROCESSOR else result
            }
        }
    }

    private suspend fun updateSelf(channel: String): AppResult {
        if (updateBase.isEmpty()) return AppResult.CURRENT
        val text = try {
            downloads.text("$updateBase/$channel.json")
        } catch (e: HttpStatusException) {
            if (e.status == 404) return AppResult.CURRENT // nothing is released yet
            throw e
        }
        val root = try {
            JSONObject(text)
        } catch (_: JSONException) {
            return AppResult.DAMAGED
        }
        val version = root.optLong("version_code")
        if (version <= ownVersion) return AppResult.CURRENT
        val url = root.optString("url")
        val hash = root.optString("sha256").lowercase()
        if (!url.startsWith("https://") || hash.length != 64) return AppResult.DAMAGED
        val installed = packages.installed(ownPackage)
        return loadAndInstall(ownPackage, url, null, installed, null, hash).first
    }

    private suspend fun loadAndInstall(
        packageName: String,
        url: String,
        signer: String?,
        installed: PackageFacts?,
        etag: String?,
        sha256: String? = null,
    ): Pair<AppResult, String?> {
        report(packageName, AppResult.LOADING)
        val file = File(cache, "$packageName.apk")
        try {
            val mark = downloads.file(url, file, etag) ?: return AppResult.CURRENT to null
            if (sha256 != null && hash(file) != sha256) return AppResult.DAMAGED to null
            val facts = packages.inspect(file) ?: return AppResult.DAMAGED to null
            verdict(packageName, facts, signer, installed)?.let { return it to mark }
            report(packageName, AppResult.INSTALLING)
            packages.install(file, facts)
            onInstalled()
            return AppResult.UPDATED to mark
        } finally {
            file.delete()
        }
    }

    /** Null: install it. */
    private fun verdict(packageName: String, apk: PackageFacts, signer: String?, installed: PackageFacts?): AppResult? = when {
        apk.packageName != packageName -> AppResult.WRONG_PACKAGE
        signer != null && signer !in apk.signers -> AppResult.WRONG_SIGNER
        installed != null && installed.signers.none { it in apk.signers } -> AppResult.WRONG_SIGNER
        apk.abis.isNotEmpty() && apk.abis.none(abis::contains) -> AppResult.WRONG_PROCESSOR
        installed != null && apk.versionCode == installed.versionCode -> AppResult.CURRENT
        installed != null && apk.versionCode < installed.versionCode -> AppResult.OLDER
        else -> null
    }

    private fun report(name: String, result: AppResult) = progress.update { it.copy(results = it.results + (name to result)) }

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    // The addresses may hold a secret in their query, so only their hash is written down.
    private fun key(packageName: String, url: String) = packageName + " " + AndroidPackages.sha256(url.toByteArray())

    private fun etag(packageName: String, url: String): String? = readEtags().optString(key(packageName, url)).ifEmpty { null }

    private fun storeEtag(packageName: String, url: String, mark: String) {
        val all = readEtags().put(key(packageName, url), mark)
        try {
            cache.mkdirs()
            etags.writeText(all.toString())
        } catch (_: IOException) {
            // only costs one more download
        }
    }

    private fun readEtags(): JSONObject = try {
        JSONObject(etags.readText())
    } catch (_: IOException) {
        JSONObject()
    } catch (_: JSONException) {
        JSONObject()
    }

    companion object {
        const val MAX_WAIT_MS = 10 * 60_000L
        private const val UNFIT = "!"
    }
}
