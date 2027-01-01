package io.github.wi_wissen.goldfish.apps

import android.util.Log
import io.github.wi_wissen.goldfish.config.AndroidApp
import io.github.wi_wissen.goldfish.config.AppSource
import io.github.wi_wissen.goldfish.config.UpdateProgress
import io.github.wi_wissen.goldfish.store.DeviceSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
    NOT_FOUND, NO_CONNECTION, REFUSED, NO_SERVER,

    /** It needs extra files (OBB) that Guppy may not put in place on this tablet. */
    NO_EXTRA_FILES,

    /** Not loaded: the file and the app would not fit. */
    NO_SPACE;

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
    /** [downloads] once more, if they can come from the network of the school. */
    private val school: SchoolDownloads? = null,
    private val archive: AppArchive? = null,
    private val github: GitHubReleases = GitHubReleases(downloads),
    /** Which of the listed apps this one looks after. */
    private val mine: (AndroidApp) -> Boolean = { true },
    /** Not for the one that looks after a few apps only. */
    private val updatesItself: Boolean = true,
    /** Waits until an app may be installed. */
    private val mayInstall: suspend () -> Unit = {},
) {
    private val progress = MutableStateFlow(UpdateState())
    val status: StateFlow<UpdateState> = progress.asStateFlow()
    private val ownProgress = MutableStateFlow<UpdateProgress?>(null)

    /** Of this app itself. Null: nobody has looked yet. */
    val own: StateFlow<UpdateProgress?> = ownProgress.asStateFlow()
    private val single = Mutex()
    private val etags = File(cache, "etags.json")

    /** After switching on every tablet waits for another while, so that they do not all load at once. */
    suspend fun runAtStart(immediately: Boolean) {
        if (!immediately) delay(random.nextLong(MAX_WAIT_MS))
        awaitNetwork()
        run()
        // Right after the setup or a start the network still changes, and a download of just then breaks off.
        for (pause in AGAIN_MS) {
            if (unreached().isEmpty()) return
            delay(pause)
            val again = unreached() // somebody may have searched meanwhile
            if (again.isEmpty()) return
            awaitNetwork()
            repeating = true
            try {
                search(again)
            } finally {
                repeating = false
            }
        }
    }

    private fun unreached(): Set<String> = progress.value.results.filterValues { it == AppResult.NO_CONNECTION }.keys

    /** The last search is over and has reached something. One address that never answers must not make it count for nothing. */
    val hasReached: Boolean get() = progress.value.run { !running && results.values.any { it != AppResult.NO_CONNECTION } }

    /** Only some apps are searched for again. */
    @Volatile private var repeating = false

    /** The internet, or a cache or server in the school: with one of them the apps come without the internet too. */
    private suspend fun awaitNetwork() {
        if (school == null) return network.await()
        while (withTimeoutOrNull(SCHOOL_AFTER_MS) { network.await() } == null) {
            if (!school.prepare().isEmpty) return
        }
    }

    /** Checks everything now. Does nothing while such a check is already running. */
    suspend fun run() = search(null)

    /** [only] these, null: everything. */
    private suspend fun search(only: Set<String>?) {
        if (!single.tryLock()) {
            if (only != null || !repeating) return
            single.lock()
        }
        try {
            val settings = settings() ?: return
            progress.update { UpdateState(running = true, if (only == null) emptyMap() else it.results) }
            cache.listFiles { file -> file.name.endsWith(".apk") }?.forEach(File::delete)
            school?.prepare()
            cache.forgetOldRemains(KEEP_MS)
            settings.android.apps.filter { mine(it) && (only == null || it.packageName in only) }.forEach { app -> guarded(app.packageName) { update(app) } }
            // Last, because Android ends this app when it is replaced.
            if (updatesItself && (only == null || ownPackage in only)) {
                guarded(ownPackage) { updateSelf(channel() ?: if (settings.device.updates == "testing") "testing" else "stable") }
            }
        } finally {
            progress.update { it.copy(running = false) }
            single.unlock()
        }
    }

    private suspend fun guarded(name: String, action: suspend () -> AppResult) {
        report(name, AppResult.CHECKING)
        school?.begin(bypass = false)
        var result = outcome(action)
        // The signer was right for a file for other processors: the publisher has no other one either.
        if (!result.ok && result != AppResult.WRONG_PROCESSOR && school?.used == true) {
            // Perhaps the cache is to blame: once more from the publisher itself. If he cannot be reached, the
            // first answer says more.
            Log.w("Guppy", "$name by way of a cache: $result, now without")
            school.begin(bypass = true)
            outcome(action).let { if (it != AppResult.NO_CONNECTION) result = it }
        }
        if (!result.ok) Log.w("Guppy", "update of $name: $result")
        report(name, result)
    }

    private suspend fun outcome(action: suspend () -> AppResult): AppResult = try {
        action()
    } catch (e: CancellationException) {
        throw e
    } catch (e: InstallException) {
        AppResult.REFUSED
    } catch (e: HttpStatusException) {
        if (e.status == 404 || e.status == 410) AppResult.NOT_FOUND else AppResult.NO_CONNECTION
    } catch (_: NoSpaceException) {
        AppResult.NO_SPACE
    } catch (e: IOException) {
        Log.w("Guppy", "no connection: ${e.javaClass.simpleName}") // not the message, it may name the address
        AppResult.NO_CONNECTION
    } catch (e: RuntimeException) {
        Log.w("Guppy", "update failed: ${e.javaClass.simpleName}")
        AppResult.REFUSED
    }

    private suspend fun update(app: AndroidApp): AppResult {
        val installed = packages.installed(app.packageName)
        val signer = app.signer
        if (installed != null && signer != null && signer !in installed.signers) return AppResult.WRONG_SIGNER
        return when (val source = app.source) {
            AppSource.SchoolServer -> {
                val apps = school?.network ?: return AppResult.NO_SERVER
                val found = (apps.uploaded ?: return AppResult.NO_SERVER).find { it.packageName == app.packageName }
                    ?: return AppResult.NOT_FOUND
                if (installed != null && found.versionCode == installed.versionCode) return AppResult.CURRENT
                if (installed != null && found.versionCode < installed.versionCode) return AppResult.OLDER
                install(app.packageName, signer, installed) { file -> withContext(Dispatchers.IO) { apps.load(found, file) } }
            }
            AppSource.FDroid -> {
                val found = fdroid.find(app.packageName, installed?.versionCode)
                    ?: return if (installed == null) AppResult.NOT_FOUND else AppResult.CURRENT
                loadAndInstall(app.packageName, found.url, signer, installed, null).first
            }
            is AppSource.Https -> fromAddress(app.packageName, source.url, signer, installed)
            // Whoever may publish there could publish anything, so the signer has to be known.
            is AppSource.GitHubRelease -> if (signer == null) AppResult.WRONG_SIGNER else fromAddress(app.packageName, github.find(source), signer, installed)
        }
    }

    private suspend fun fromAddress(packageName: String, url: String, signer: String?, installed: PackageFacts?): AppResult {
        // A file for other processors stays wrong until it changes, so it is not loaded at every start.
        val name = if (installed == null) packageName + UNFIT else packageName
        val known = etag(name, url)
        val (result, mark) = loadAndInstall(packageName, url, signer, installed, known)
        if (mark != null && result.ok) storeEtag(packageName, url, mark)
        if (mark != null && result == AppResult.WRONG_PROCESSOR && installed == null) storeEtag(name, url, mark)
        return if (known != null && installed == null && result == AppResult.CURRENT) AppResult.WRONG_PROCESSOR else result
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
        if (version <= ownVersion) {
            ownProgress.value = UpdateProgress.CURRENT
            return AppResult.CURRENT
        }
        val url = root.optString("url")
        val hash = root.optString("sha256").lowercase()
        if (!url.startsWith("https://") || hash.length != 64) return AppResult.DAMAGED
        val installed = packages.installed(ownPackage)
        ownProgress.value = UpdateProgress.LOADING
        try {
            return loadAndInstall(ownPackage, url, null, installed, null, hash).first
        } finally {
            ownProgress.value = UpdateProgress.WAITING // whoever gets here is still the old one
        }
    }

    private suspend fun loadAndInstall(
        packageName: String,
        url: String,
        signer: String?,
        installed: PackageFacts?,
        etag: String?,
        sha256: String? = null,
    ): Pair<AppResult, String?> {
        var mark: String? = null
        // Nothing on the tablet knows the signer of a new app: a cache alone cannot vouch for it.
        val publisher = school?.direct?.takeIf { signer == null && installed == null }
        val genuine: suspend (File, PackageFacts) -> Boolean = { file, facts ->
            publisher == null || school?.used != true || SigningBlock.isPublishers(file, facts.signers, publisher, url)
        }
        val result = install(packageName, signer, installed, genuine) { file ->
            mark = downloads.file(url, file, etag) ?: return@loadAndInstall AppResult.CURRENT to null
            if (sha256 != null && hash(file) != sha256) return@loadAndInstall AppResult.DAMAGED to null
        }
        return result to mark
    }

    /** [load] writes the APK, everything else is checked here. */
    private suspend inline fun install(
        packageName: String,
        signer: String?,
        installed: PackageFacts?,
        noinline genuine: suspend (File, PackageFacts) -> Boolean = { _, _ -> true },
        load: (File) -> Unit,
    ): AppResult {
        report(packageName, AppResult.LOADING)
        val file = File(cache, "$packageName.apk")
        try {
            load(file)
            if (archive?.isArchive(file) == true) return installParts(archive, packageName, signer, installed, file)
            val facts = packages.inspect(file) ?: return AppResult.DAMAGED
            verdict(packageName, facts, signer, installed)?.let { return it }
            if (!genuine(file, facts)) return AppResult.WRONG_SIGNER
            mayInstall()
            report(packageName, AppResult.INSTALLING)
            packages.install(file, facts)
            onInstalled()
            return AppResult.UPDATED
        } finally {
            file.delete()
        }
    }

    /** The school has uploaded an app as the publisher gave it, in several parts. */
    private suspend fun installParts(archive: AppArchive, packageName: String, signer: String?, installed: PackageFacts?, file: File): AppResult {
        val unpacked = try {
            archive.open(file, file.name, File(cache, "parts"))
        } catch (e: ArchiveException) {
            Log.w("Guppy", "$packageName: ${e.problem}")
            return when (e.problem) {
                ArchiveProblem.WRONG_PROCESSOR -> AppResult.WRONG_PROCESSOR
                ArchiveProblem.EXTRA_FILES -> AppResult.NO_EXTRA_FILES
                ArchiveProblem.NO_SPACE -> AppResult.NO_SPACE
                else -> AppResult.DAMAGED
            }
        }
        return unpacked.use { app ->
            // Without a signer nobody has said whose app it is, and there is no publisher to ask as for a single file.
            if (signer == null && installed == null) return AppResult.WRONG_SIGNER
            val facts = packages.inspect(app.base) ?: return AppResult.DAMAGED
            verdict(packageName, facts, signer, installed)?.let { return it }
            report(packageName, AppResult.INSTALLING)
            packages.install(app.base, facts, app.parts)
            onInstalled()
            AppResult.UPDATED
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

        /** So long the beginning of a file that broke off is kept. */
        const val KEEP_MS = 14 * 24 * 60 * 60_000L

        /** Without internet for this long: is there a cache? */
        const val SCHOOL_AFTER_MS = 60_000L

        /** The pauses after a start at which something could not be reached. */
        private val AGAIN_MS = listOf(15_000L, 60_000L, 5 * 60_000L, 15 * 60_000L)
    }
}
