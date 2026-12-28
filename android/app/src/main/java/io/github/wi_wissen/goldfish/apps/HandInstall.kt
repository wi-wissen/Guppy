package io.github.wi_wissen.goldfish.apps

import io.github.wi_wissen.goldfish.config.AndroidApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Why an app from a file is not installed. */
sealed interface HandProblem {
    data class File(val problem: ArchiveProblem) : HandProblem

    /** The list of the school or the installed app has another signer. */
    data object OtherSigner : HandProblem
    data object Older : HandProblem
    data object Refused : HandProblem
    data object NoExtraFiles : HandProblem

    /** Guppy itself comes only from its own address. */
    data object Guppy : HandProblem
}

sealed interface HandState {
    data object Reading : HandState

    /** What the admin sees before anything happens. [known]: the list or the installed app has this signer too. */
    data class Ready(val label: String, val facts: PackageFacts, val installed: String?, val known: Boolean, val parts: Int, val extras: Int) : HandState
    data class Installing(val label: String) : HandState
    data class Done(val label: String, val version: String) : HandState
    data class Failed(val problem: HandProblem) : HandState
}

/** An admin installs an app from a file on this one tablet: from a USB stick, a drive or the tablet itself. */
class HandInstall(
    private val packages: Packages,
    private val archive: AppArchive,
    private val extras: ExtraFiles,
    private val folder: File,
    private val ownPackage: String,
    private val listed: () -> List<AndroidApp>,
    private val label: (File) -> String?,
    /** Keeps the app over a reset, although no list names it. */
    private val remember: (String) -> Unit,
    private val onInstalled: () -> Unit,
) {
    private val progress = MutableStateFlow<HandState?>(null)
    val state: StateFlow<HandState?> = progress.asStateFlow()
    private val single = Mutex()
    private var app: UnpackedApp? = null

    /** [open] gives the file somebody has chosen, [name] is how it is called there. */
    suspend fun read(name: String, open: () -> InputStream?) = alone {
        clear()
        progress.value = HandState.Reading
        progress.value = try {
            withContext(Dispatchers.IO) { look(name, open) }
        } catch (e: ArchiveException) {
            HandState.Failed(HandProblem.File(e.problem))
        } catch (e: IOException) {
            HandState.Failed(HandProblem.File(ArchiveProblem.DAMAGED))
        } catch (e: RuntimeException) { // the file can come from any app
            HandState.Failed(HandProblem.File(ArchiveProblem.DAMAGED))
        }
        if (progress.value !is HandState.Ready) clear()
    }

    private suspend fun look(name: String, open: () -> InputStream?): HandState {
        val file = File(folder, "file")
        folder.mkdirs()
        (open() ?: throw IOException("no file")).use { input -> copy(input, file) }
        val unpacked = archive.open(file, name, File(folder, "parts")).also { app = it }
        val facts = packages.inspect(unpacked.base) ?: throw ArchiveException(ArchiveProblem.DAMAGED)
        if (facts.abis.isNotEmpty() && facts.abis.none(archive.device.abis::contains)) throw ArchiveException(ArchiveProblem.WRONG_PROCESSOR)
        if (facts.packageName == ownPackage) return HandState.Failed(HandProblem.Guppy)
        val installed = packages.installed(facts.packageName)
        val signer = listed().find { it.packageName == facts.packageName }?.signer
        return when {
            signer != null && signer !in facts.signers -> HandState.Failed(HandProblem.OtherSigner)
            installed != null && installed.signers.none { it in facts.signers } -> HandState.Failed(HandProblem.OtherSigner)
            installed != null && installed.versionCode > facts.versionCode -> HandState.Failed(HandProblem.Older)
            unpacked.extras.isNotEmpty() && !extras.canPlace(facts.packageName, unpacked.extras.sumOf { it.file.length() }) -> HandState.Failed(HandProblem.NoExtraFiles)
            else -> HandState.Ready(label(unpacked.base) ?: facts.packageName, facts, installed?.versionName, signer != null || installed != null, unpacked.parts.size, unpacked.extras.size)
        }
    }

    private fun copy(input: InputStream, file: File) = file.outputStream().use { output ->
        val buffer = ByteArray(256 * 1024)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > MOST) throw ArchiveException(ArchiveProblem.TOO_LARGE)
            if (folder.usableSpace < SPARE) throw ArchiveException(ArchiveProblem.NO_SPACE)
            output.write(buffer, 0, count)
        }
    }

    /** After the admin has seen [HandState.Ready]. */
    suspend fun install() = alone {
        val ready = progress.value as? HandState.Ready ?: return@alone
        val unpacked = app ?: return@alone
        progress.value = HandState.Installing(ready.label)
        progress.value = try {
            remember(ready.facts.packageName)
            packages.install(unpacked.base, ready.facts, unpacked.parts)
            if (placed(ready, unpacked)) {
                onInstalled()
                HandState.Done(ready.label, ready.facts.versionName)
            } else {
                HandState.Failed(HandProblem.NoExtraFiles)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            HandState.Failed(HandProblem.Refused)
        } catch (_: RuntimeException) {
            HandState.Failed(HandProblem.Refused)
        } finally {
            clear()
        }
    }

    private suspend fun placed(ready: HandState.Ready, unpacked: UnpackedApp): Boolean = try {
        if (unpacked.extras.isNotEmpty()) extras.place(ready.facts.packageName, unpacked.extras)
        true
    } catch (_: IOException) {
        if (ready.installed == null) packages.remove(ready.facts.packageName) // it would not work without them
        false
    }

    /** The admin has seen how it ended, or does not want it. */
    suspend fun dismiss() = alone {
        clear()
        progress.value = null
    }

    private suspend fun alone(action: suspend () -> Unit) {
        if (!single.tryLock()) return
        try {
            action()
        } finally {
            single.unlock()
        }
    }

    private fun clear() {
        app?.close()
        app = null
        folder.deleteRecursively()
    }

    private companion object {
        const val MOST = 4L shl 30
        const val SPARE = 200L shl 20
    }
}
