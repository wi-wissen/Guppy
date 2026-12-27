package io.github.wi_wissen.goldfish.files

import android.content.Context
import android.provider.DocumentsContract
import android.util.Log
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.config.AccountLook
import io.github.wi_wissen.goldfish.config.NetdriveService
import io.github.wi_wissen.goldfish.drives.DriveException
import io.github.wi_wissen.goldfish.drives.DriveFactory
import io.github.wi_wissen.goldfish.drives.DrivePath
import io.github.wi_wissen.goldfish.drives.DriveProblem
import io.github.wi_wissen.goldfish.drives.DriveSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Who is signed in to "Meine Dateien". The Android account stays the same, only the drives come and go. */
class FilesController(
    private val context: Context,
    private val graph: AppGraph,
    private val factory: DriveFactory = DriveFactory.network(
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build(),
    ),
) {
    private val current = MutableStateFlow<DriveSession?>(null)

    /** Null: nobody is signed in, "Gast". */
    val session: StateFlow<DriveSession?> = current.asStateFlow()

    private val personalLook = MutableStateFlow<AccountLook?>(null)

    /** "Darstellung" from the person's own drive. */
    val look: StateFlow<AccountLook?> = personalLook.asStateFlow()

    /** Files that apps have written and that are on their way to a drive. */
    val uploads = Uploads(context, this, File(context.cacheDir, "drives"), graph.scope)

    private val signing = Mutex()

    val services: List<NetdriveService> get() = graph.config.settings()?.netdrives?.services.orEmpty()
    val isLocked: Boolean get() = Block.DRIVES in graph.blocks.active.value

    init {
        uploads.forgetAll() // what an earlier process left behind belongs to nobody
        graph.scope.launch {
            graph.blocks.active.collect { if (Block.DRIVES in it) end() }
        }
    }

    /** Null: signed in. The array is overwritten. */
    suspend fun signIn(service: NetdriveService, user: String, password: CharArray): DriveProblem? {
        if (!signing.tryLock()) return DriveProblem.BUSY
        try {
            if (isLocked) return DriveProblem.CLOSED
            end()
            val opened = withContext(Dispatchers.IO) {
                DriveSession.signIn(service, user, password, factory, context.getString(R.string.files_drive))
            }
            // The teacher may have locked the drives while the server was answering.
            if (isLocked) {
                opened.abort()
                return DriveProblem.CLOSED
            }
            personalLook.value = withContext(Dispatchers.IO) { readLook(opened) }
            change(opened)
            return null
        } catch (e: DriveException) {
            return e.problem
        } finally {
            password.fill('\u0000')
            signing.unlock()
        }
    }

    /** Waits for running transfers. False: they need longer, nothing was disconnected. */
    suspend fun signOut(): Boolean = withContext(Dispatchers.IO) {
        val open = current.value ?: return@withContext true
        if (!uploads.awaitAll(WAIT_MS) || !open.signOut(WAIT_MS)) return@withContext false
        end()
        true
    }

    /** At once: the teacher has locked the drives, the tablet is reset, or "Trotzdem trennen". */
    fun end() {
        val open = current.value ?: return
        change(null)
        personalLook.value = null
        open.abort()
        uploads.forgetAll()
    }

    private fun change(next: DriveSession?) {
        current.value = next
        // The file dialogs of Android show the new drives, or none.
        context.contentResolver.notifyChange(DocumentsContract.buildRootsUri(DriveDocumentsProvider.AUTHORITY), null)
        graph.pupil.service.value?.setUser(next?.user.orEmpty())
    }

    /** The file is written by pupils: read little, and take only what the check lets through. */
    private fun readLook(session: DriveSession): AccountLook? {
        val drive = session.drives.find { it.personal && it.problem == null } ?: return null
        return try {
            session.open(drive.id, DrivePath.ROOT.child(AccountLook.FILE_NAME)).use { file ->
                val buffer = ByteArray(AccountLook.MAX_BYTES + 1)
                var length = 0
                while (length < buffer.size) {
                    val count = file.read(length.toLong(), buffer, length, buffer.size - length)
                    if (count <= 0) break
                    length += count
                }
                AccountLook.parse(buffer.copyOf(length), Wallpapers.IDS)
            }
        } catch (e: DriveException) {
            if (e.problem != DriveProblem.NOT_FOUND) Log.w("Guppy", "appearance not read: ${e.problem}")
            null
        }
    }

    private companion object {
        const val WAIT_MS = 30_000L
    }
}

/** The pictures of Goldfish OS that a person or the school can choose. */
object Wallpapers {
    val IDS = setOf("beach", "elephant", "flowers", "jellyfish", "kitten", "mountains-stars", "mountains-sunset")
}
