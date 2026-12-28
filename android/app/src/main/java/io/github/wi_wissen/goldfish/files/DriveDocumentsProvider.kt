package io.github.wi_wissen.goldfish.files

import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.StrictMode
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import android.webkit.MimeTypeMap
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.drives.DriveEntry
import io.github.wi_wissen.goldfish.drives.DriveException
import io.github.wi_wissen.goldfish.drives.DriveFile
import io.github.wi_wissen.goldfish.drives.DrivePath
import io.github.wi_wissen.goldfish.drives.DriveProblem
import io.github.wi_wissen.goldfish.drives.DriveSearch
import io.github.wi_wissen.goldfish.drives.DriveSession
import io.github.wi_wissen.goldfish.graph
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** Shows every connected drive in the file dialogs of Android, to open and to save. */
class DriveDocumentsProvider : DocumentsProvider() {
    // Reading waits for the network; one thread for each open file keeps them apart.
    private fun newHandler() = HandlerThread("drive-read").apply { start() }

    override fun onCreate() = true

    private val files get() = requireContext().graph.files

    /** "<sign-in>-<drive>:/<path>". An id of an earlier sign-in is unknown, whoever is signed in now. */
    private inner class Id(text: String) {
        val drive: String
        val path: DrivePath
        val session: DriveSession

        init {
            val dash = text.indexOf('-')
            val colon = text.indexOf(':')
            if (dash < 0 || colon < dash) throw FileNotFoundException("unknown document")
            try {
                session = files.sessionOf(text.substring(0, dash))
                drive = text.substring(dash + 1, colon)
                path = DrivePath.parse(text.substring(colon + 1).removePrefix("/"))
            } catch (_: DriveException) {
                files.onOldRoot()
                throw FileNotFoundException("unknown document")
            }
        }
    }

    override fun queryRoots(projection: Array<String>?): Cursor {
        val cursor = MatrixCursor(projection ?: ROOT_COLUMNS)
        val session = files.session.value ?: return cursor
        session.drives.filter { it.problem == null }.forEach { drive ->
            cursor.newRow()
                .add(Root.COLUMN_ROOT_ID, files.rootId(drive.id))
                .add(Root.COLUMN_DOCUMENT_ID, files.documentId(drive.id, DrivePath.ROOT))
                .add(Root.COLUMN_TITLE, drive.name)
                .add(Root.COLUMN_SUMMARY, session.user)
                .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD or Root.FLAG_SUPPORTS_SEARCH)
                .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
                .add(Root.COLUMN_MIME_TYPES, "*/*")
        }
        return cursor
    }

    override fun queryDocument(documentId: String, projection: Array<String>?): Cursor {
        val id = Id(documentId)
        val cursor = MatrixCursor(projection ?: DOCUMENT_COLUMNS)
        if (id.path.isRoot) {
            val drive = id.session.drives.find { it.id == id.drive } ?: throw FileNotFoundException("unknown drive")
            cursor.newRow()
                .add(Document.COLUMN_DOCUMENT_ID, documentId)
                .add(Document.COLUMN_DISPLAY_NAME, drive.name)
                .add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
                .add(Document.COLUMN_FLAGS, Document.FLAG_DIR_SUPPORTS_CREATE)
        } else {
            cursor.add(id.drive, drive { id.session.use(id.drive) { drive -> drive.stat(id.path) } })
        }
        return cursor
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<String>?, sortOrder: String?): Cursor {
        val id = Id(parentDocumentId)
        val cursor = Entries(projection)
        try {
            online { id.session.use(id.drive) { it.list(id.path) } }
                .filter { !it.name.startsWith(".") }
                .forEach { cursor.add(id.drive, it) }
        } catch (e: DriveException) {
            cursor.problem = requireContext().getString(e.problem.text())
        }
        cursor.setNotificationUri(
            requireContext().contentResolver,
            DocumentsContract.buildChildDocumentsUri(AUTHORITY, parentDocumentId),
        )
        return cursor
    }

    private class Entries(projection: Array<String>?) : MatrixCursor(projection ?: DOCUMENT_COLUMNS) {
        var problem: String? = null
        var note: String? = null
        override fun getExtras(): Bundle = Bundle().apply {
            problem?.let { putString(DocumentsContract.EXTRA_ERROR, it) }
            note?.let { putString(DocumentsContract.EXTRA_INFO, it) }
        }
    }

    /** With every letter typed Android's file app asks again; the search before is of no use any more. */
    private val searches = AtomicInteger()

    override fun querySearchDocuments(rootId: String, query: String, projection: Array<String>?): Cursor {
        val root = Id("$rootId:/")
        val session = root.session
        val mine = searches.incrementAndGet()
        val cursor = Entries(projection)
        try {
            // A transfer of its own for each folder: so a sign-out waits for one folder at most and then ends the search.
            val found = DriveSearch().run(query) { folder ->
                if (searches.get() != mine) throw DriveException(DriveProblem.CLOSED)
                online { session.use(root.drive) { it.list(folder) } }
            }
            found.entries.forEach { cursor.add(root.drive, it) }
            if (!found.complete) cursor.note = requireContext().getString(R.string.files_search_part)
        } catch (e: DriveException) {
            cursor.problem = requireContext().getString(e.problem.text())
        }
        // The names must not get addresses of the next person.
        if (files.session.value !== session) throw FileNotFoundException("signed out")
        return cursor
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        val parent = Id(parentDocumentId)
        val child = Id(documentId)
        return parent.drive == child.drive && child.path.startsWith(parent.path)
    }

    override fun getDocumentType(documentId: String): String {
        val id = Id(documentId)
        if (id.path.isRoot) return Document.MIME_TYPE_DIR
        return drive { id.session.use(id.drive) { drive -> drive.stat(id.path) } }.mimeType()
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val id = Id(documentId)
        val session = id.session
        if ('w' in mode) {
            return writing(session, id, mode) {
                files.uploads.open(session, id.drive, id.path, mode, isCopy = files.isFileApp(caller())) {
                    try {
                        session.use(id.drive) { drive -> drive.stat(id.path) }
                    } catch (e: DriveException) {
                        if (e.problem != DriveProblem.NOT_FOUND) throw e
                        null
                    }
                }
            }
        }
        files.uploads.waiting(session, id.drive, id.path)?.let { return it }
        val file = drive { session.open(id.drive, id.path) }
        // Servers that do not tell the size can only be read as a whole.
        if (file.entry.size < 0) return drive { file.use { whole(it) } }
        val thread = newHandler()
        return try {
            requireContext().getSystemService(StorageManager::class.java)
                .openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, Reader(file, thread), Handler(thread.looper))
        } catch (e: Exception) {
            file.close()
            thread.quitSafely()
            throw FileNotFoundException(e.javaClass.simpleName)
        }
    }

    /** Null: Android does not know. Android 11 throws for a caller without a name, such as its own command "content". */
    private fun caller(): String? = try {
        callingPackage
    } catch (e: RuntimeException) {
        Log.w("Guppy", "a caller without a name: ${e.javaClass.simpleName}")
        null
    }

    /**
     * What an app cannot save must not fail in silence, whatever the app itself says about it. One that also asks to
     * read ("rw") may only want to look at the file.
     */
    private fun <T> writing(session: DriveSession, id: Id, mode: String, work: () -> T): T = try {
        drive(work)
    } catch (e: Exception) {
        if ('r' !in mode) files.uploads.tellRefused(session, id.path.name)
        if (e is IOException) throw e
        // Another exception would end the app that saves.
        Log.w("Guppy", "not opened for writing: ${e.javaClass.simpleName}")
        throw FileNotFoundException(e.javaClass.simpleName)
    }

    private fun whole(file: DriveFile): ParcelFileDescriptor {
        val local = java.io.File.createTempFile("read", null, requireContext().cacheDir)
        try {
            file.copyTo(local)
            return ParcelFileDescriptor.open(local, ParcelFileDescriptor.MODE_READ_ONLY)
        } finally {
            local.delete() // the open file stays readable
        }
    }

    private class Reader(private val file: DriveFile, private val thread: HandlerThread) : ProxyFileDescriptorCallback() {
        override fun onGetSize(): Long = file.entry.size

        override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
            var done = 0
            try {
                while (done < size) {
                    val count = file.read(offset + done, data, done, size - done)
                    if (count <= 0) break
                    done += count
                }
            } catch (_: DriveException) {
                throw ErrnoException("read", OsConstants.EIO)
            }
            return done
        }

        override fun onRelease() {
            file.close()
            thread.quitSafely()
        }
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val parent = Id(parentDocumentId)
        val session = parent.session
        val name = displayName.replace('/', '_').replace('\\', '_').replace(':', '_')
        val path = drive {
            if (mimeType == Document.MIME_TYPE_DIR) {
                parent.path.child(name).also { path -> session.use(parent.drive) { it.createFolder(path) } }
            } else {
                parent.path.child(files.uploads.add(session, parent.drive, parent.path, named(name, mimeType)) { it.createNewFile() })
            }
        }
        files.changed(parent.drive, parent.path)
        return files.documentId(parent.drive, path)
    }

    override fun deleteDocument(documentId: String) {
        val id = Id(documentId)
        drive { id.session.use(id.drive) { it.delete(id.path) } }
        revokeDocumentPermission(documentId)
        id.path.parent?.let { files.changed(id.drive, it) }
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        val id = Id(documentId)
        val parent = id.path.parent ?: throw FileNotFoundException("the drive itself")
        val path = drive { parent.child(displayName).also { target -> id.session.use(id.drive) { it.move(id.path, target) } } }
        files.changed(id.drive, parent)
        return files.documentId(id.drive, path)
    }

    /**
     * The server moves it, however large it is. Where that fails, Android's file app copies the content and deletes the
     * old file, as between two drives.
     */
    override fun moveDocument(sourceDocumentId: String, sourceParentDocumentId: String, targetParentDocumentId: String): String {
        val source = Id(sourceDocumentId)
        val target = Id(targetParentDocumentId)
        val folder = source.path.parent ?: throw FileNotFoundException("the drive itself")
        if (source.drive != target.drive || source.session !== target.session) throw FileNotFoundException("another drive")
        if (target.path.startsWith(source.path)) throw FileNotFoundException("into itself")
        val path = drive {
            if (files.uploads.isWaiting(source.session, source.drive, source.path)) throw DriveException(DriveProblem.BUSY)
            target.path.child(source.path.name).also { to -> source.session.use(source.drive) { it.move(source.path, to) } }
        }
        revokeDocumentPermission(sourceDocumentId)
        files.changed(source.drive, folder)
        files.changed(source.drive, target.path)
        return files.documentId(source.drive, path)
    }

    /**
     * An app may ask from its main thread, where Android forbids the network, and Android hands this ban over to the
     * thread that answers here. But the drive is our network, not that of the app: it waits as for any other file.
     */
    private fun <T> online(work: () -> T): T {
        val before = StrictMode.getThreadPolicy()
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder(before).permitNetwork().build())
        try {
            return work()
        } finally {
            StrictMode.setThreadPolicy(before)
        }
    }

    /** What a drive cannot do becomes the exception Android expects, with a sentence for people. */
    private fun <T> drive(work: () -> T): T = try {
        online(work)
    } catch (e: DriveException) {
        throw FileNotFoundException(requireContext().getString(e.problem.text()))
    }

    private fun MatrixCursor.add(drive: String, entry: DriveEntry) {
        val common = Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME or Document.FLAG_SUPPORTS_MOVE
        newRow()
            .add(Document.COLUMN_DOCUMENT_ID, files.documentId(drive, entry.path))
            .add(Document.COLUMN_DISPLAY_NAME, entry.name)
            .add(Document.COLUMN_MIME_TYPE, entry.mimeType())
            .add(Document.COLUMN_LAST_MODIFIED, entry.modified?.toEpochMilli())
            .add(Document.COLUMN_SIZE, entry.size.takeIf { it >= 0 && !entry.isFolder })
            .add(Document.COLUMN_FLAGS, common or if (entry.isFolder) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE)
    }

    companion object {
        const val AUTHORITY = "io.github.wi_wissen.goldfish.files"

        private val ROOT_COLUMNS = arrayOf(
            Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_SUMMARY, Root.COLUMN_FLAGS,
            Root.COLUMN_ICON, Root.COLUMN_MIME_TYPES,
        )
        private val DOCUMENT_COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_SIZE, Document.COLUMN_FLAGS,
        )

        val ALL: Uri = Uri.parse("content://$AUTHORITY")

        /** An app may ask for "Brief" as PDF; without the ending no other device would open it. */
        fun named(name: String, mimeType: String): String {
            val known = MimeTypeMap.getSingleton()
            if (known.getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) == mimeType) return name
            val ending = known.getExtensionFromMimeType(mimeType) ?: return name
            return if (mimeType == "application/octet-stream") name else "$name.$ending"
        }
    }
}

fun DriveEntry.mimeType(): String = if (isFolder) {
    Document.MIME_TYPE_DIR
} else {
    MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
}

fun DriveProblem.text(): Int = when (this) {
    DriveProblem.SIGN_IN -> R.string.drive_sign_in
    DriveProblem.UNREACHABLE -> R.string.drive_unreachable
    DriveProblem.INSECURE -> R.string.drive_insecure
    DriveProblem.NOT_FOUND -> R.string.drive_not_found
    DriveProblem.DENIED -> R.string.drive_denied
    DriveProblem.EXISTS -> R.string.drive_exists
    DriveProblem.FULL -> R.string.drive_full
    DriveProblem.BUSY -> R.string.drive_busy
    DriveProblem.CHANGED -> R.string.drive_changed
    DriveProblem.BAD_NAME -> R.string.drive_bad_name
    DriveProblem.CLOSED -> R.string.drive_closed
    DriveProblem.OTHER -> R.string.drive_other
}
