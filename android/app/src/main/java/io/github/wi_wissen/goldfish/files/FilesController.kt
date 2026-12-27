package io.github.wi_wissen.goldfish.files

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import io.github.wi_wissen.goldfish.reset.ResetState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.UUID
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
    val uploads = Uploads(context, this, File(context.noBackupFilesDir, "drives"), graph.scope)

    private val signing = Mutex()

    // Under the lock: how often everything was ended, and the mark of this sign-in inside the ids of its documents.
    private val lock = Any()
    private var endings = 0
    private var mark = ""

    /** An address that means nothing after signing out. Apps can keep the permission for an address for ever. */
    fun documentId(drive: String, path: DrivePath): String = synchronized(lock) { "$mark-$drive:$path" }

    /** The session an address was made for. Throws if it is over. */
    fun sessionOf(mark: String): DriveSession = synchronized(lock) {
        current.value?.takeIf { mark.isNotEmpty() && mark == this.mark } ?: throw DriveException(DriveProblem.CLOSED)
    }

    val services: List<NetdriveService> get() = graph.config.settings()?.netdrives?.services.orEmpty()
    val isLocked: Boolean get() = Block.DRIVES in graph.blocks.active.value

    init {
        uploads.clearLeftovers(graph.bootCount())
        graph.scope.launch {
            graph.blocks.active.collect { if (Block.DRIVES in it) end() }
        }
    }

    /** Null: signed in. The array is overwritten. */
    suspend fun signIn(service: NetdriveService, user: String, password: CharArray): DriveProblem? {
        if (!signing.tryLock()) return DriveProblem.BUSY
        var unused: DriveSession? = null
        try {
            if (isLocked) return DriveProblem.CLOSED
            end()
            val ticket = synchronized(lock) { endings }
            val opened = withContext(Dispatchers.IO) {
                // Kept at once: when the page is closed meanwhile, withContext does not return it.
                DriveSession.signIn(service, user, password, factory, context.getString(R.string.files_drive)).also { unused = it }
            }
            val wanted = withContext(Dispatchers.IO) { readLook(opened) }
            // While the server was answering, the teacher may have locked the drives, or the tablet was reset.
            val current = synchronized(lock) {
                (ticket == endings && !isLocked && graph.reset.status.value is ResetState.Idle).also {
                    if (it) {
                        mark = UUID.randomUUID().toString().replace("-", "")
                        personalLook.value = wanted
                        change(opened)
                    }
                }
            }
            if (!current) return DriveProblem.CLOSED
            unused = null
            return null
        } catch (e: DriveException) {
            return e.problem
        } finally {
            password.fill('\u0000')
            unused?.let { graph.scope.launch(Dispatchers.IO) { it.abort() } }
            signing.unlock()
        }
    }

    fun uri(drive: String, path: DrivePath): Uri = DocumentsContract.buildDocumentUri(DriveDocumentsProvider.AUTHORITY, documentId(drive, path))

    /** A folder has another content now. */
    fun changed(drive: String, folder: DrivePath) = context.contentResolver.notifyChange(
        DocumentsContract.buildChildDocumentsUri(DriveDocumentsProvider.AUTHORITY, documentId(drive, folder)),
        null,
    )

    /**
     * Waits for running transfers. False: they need longer, nothing was disconnected. Whoever asked may close the page
     * meanwhile. The person has said that they are leaving, so then it ends in any case.
     */
    suspend fun signOut(): Boolean {
        val open = current.value ?: return true
        val work = graph.scope.async(Dispatchers.IO) {
            (uploads.awaitAll(waitMs) && open.signOut(waitMs)).also { if (it) end(open) }
        }
        try {
            return work.await()
        } catch (e: CancellationException) {
            graph.scope.launch(Dispatchers.IO) { if (!work.await() && end(open)) uploads.tellLost() }
            throw e
        }
    }

    internal var waitMs = 30_000L

    /** At once: the teacher has locked the drives, the tablet is reset, or "Trotzdem trennen". */
    fun end() {
        end(null)
    }

    /** False: [only] has ended already, and perhaps somebody else is signed in now. */
    private fun end(only: DriveSession?): Boolean {
        val open = synchronized(lock) {
            if (only != null && current.value !== only) return false
            endings++ // also stops a sign-in that is on its way
            mark = ""
            personalLook.value = null
            current.value?.also { change(null) }
        }
        open?.abort()
        uploads.forgetAll()
        if (open != null) context.revokeUriPermission(DriveDocumentsProvider.ALL, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        return true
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
}

/** The pictures of Goldfish OS that a person or the school can choose. */
object Wallpapers {
    val IDS = setOf("beach", "elephant", "flowers", "jellyfish", "kitten", "mountains-stars", "mountains-sunset")
}
