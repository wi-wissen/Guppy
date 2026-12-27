package io.github.wi_wissen.goldfish.files

import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.system.ErrnoException
import android.system.OsConstants
import android.webkit.MimeTypeMap
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.drives.DriveEntry
import io.github.wi_wissen.goldfish.drives.DriveException
import io.github.wi_wissen.goldfish.drives.DriveFile
import io.github.wi_wissen.goldfish.drives.DrivePath
import io.github.wi_wissen.goldfish.drives.DriveProblem
import io.github.wi_wissen.goldfish.drives.DriveSession
import io.github.wi_wissen.goldfish.graph
import java.io.FileNotFoundException

/** Shows every connected drive in the file dialogs of Android, to open and to save. */
class DriveDocumentsProvider : DocumentsProvider() {
    // Reading waits for the network; one thread for each open file keeps them apart.
    private fun newHandler() = HandlerThread("drive-read").apply { start() }

    override fun onCreate() = true

    private val files get() = requireContext().graph.files

    private fun session(): DriveSession = files.session.value ?: throw FileNotFoundException("nobody is signed in")

    /** "<drive>:<path>" */
    private class Id(val drive: String, val path: DrivePath) {
        override fun toString() = "$drive:$path"

        companion object {
            fun parse(text: String): Id {
                val at = text.indexOf(':')
                if (at < 0) throw FileNotFoundException("unknown document")
                return try {
                    Id(text.substring(0, at), DrivePath.parse(text.substring(at + 1)))
                } catch (_: DriveException) {
                    throw FileNotFoundException("unknown document")
                }
            }
        }
    }

    override fun queryRoots(projection: Array<String>?): Cursor {
        val cursor = MatrixCursor(projection ?: ROOT_COLUMNS)
        val session = files.session.value ?: return cursor
        session.drives.filter { it.problem == null }.forEach { drive ->
            cursor.newRow()
                .add(Root.COLUMN_ROOT_ID, drive.id)
                .add(Root.COLUMN_DOCUMENT_ID, Id(drive.id, DrivePath.ROOT).toString())
                .add(Root.COLUMN_TITLE, drive.name)
                .add(Root.COLUMN_SUMMARY, session.user)
                .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD)
                .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
                .add(Root.COLUMN_MIME_TYPES, "*/*")
        }
        return cursor
    }

    override fun queryDocument(documentId: String, projection: Array<String>?): Cursor {
        val id = Id.parse(documentId)
        val cursor = MatrixCursor(projection ?: DOCUMENT_COLUMNS)
        if (id.path.isRoot) {
            val drive = session().drives.find { it.id == id.drive } ?: throw FileNotFoundException("unknown drive")
            cursor.newRow()
                .add(Document.COLUMN_DOCUMENT_ID, documentId)
                .add(Document.COLUMN_DISPLAY_NAME, drive.name)
                .add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
                .add(Document.COLUMN_FLAGS, Document.FLAG_DIR_SUPPORTS_CREATE)
        } else {
            cursor.add(id.drive, drive { it.use(id.drive) { drive -> drive.stat(id.path) } })
        }
        return cursor
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<String>?, sortOrder: String?): Cursor {
        val id = Id.parse(parentDocumentId)
        val cursor = object : MatrixCursor(projection ?: DOCUMENT_COLUMNS) {
            var problem: String? = null
            override fun getExtras(): Bundle = Bundle().apply { problem?.let { putString(DocumentsContract.EXTRA_ERROR, it) } }
        }
        try {
            session().use(id.drive) { it.list(id.path) }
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

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        val parent = Id.parse(parentDocumentId)
        val child = Id.parse(documentId)
        return parent.drive == child.drive && child.path.startsWith(parent.path)
    }

    override fun getDocumentType(documentId: String): String {
        val id = Id.parse(documentId)
        if (id.path.isRoot) return Document.MIME_TYPE_DIR
        return drive { it.use(id.drive) { drive -> drive.stat(id.path) } }.mimeType()
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val id = Id.parse(documentId)
        val session = session()
        if ('w' in mode) {
            return drive {
                val existing = try {
                    session.use(id.drive) { drive -> drive.stat(id.path) }
                } catch (e: DriveException) {
                    if (e.problem != DriveProblem.NOT_FOUND) throw e
                    null
                }
                files.uploads.open(session, id.drive, id.path, existing, mode)
            }
        }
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
        val parent = Id.parse(parentDocumentId)
        val session = session()
        val name = displayName.replace('/', '_').replace('\\', '_').replace(':', '_')
        val path = drive {
            if (mimeType == Document.MIME_TYPE_DIR) {
                parent.path.child(name).also { path -> session.use(parent.drive) { it.createFolder(path) } }
            } else {
                parent.path.child(files.uploads.add(session, parent.drive, parent.path, named(name, mimeType)) { it.createNewFile() })
            }
        }
        changed(requireContext(), parent.drive, parent.path)
        return Id(parent.drive, path).toString()
    }

    override fun deleteDocument(documentId: String) {
        val id = Id.parse(documentId)
        drive { session -> session.use(id.drive) { it.delete(id.path) } }
        revokeDocumentPermission(documentId)
        id.path.parent?.let { changed(requireContext(), id.drive, it) }
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        val id = Id.parse(documentId)
        val parent = id.path.parent ?: throw FileNotFoundException("the drive itself")
        val path = drive { session -> parent.child(displayName).also { target -> session.use(id.drive) { it.move(id.path, target) } } }
        changed(requireContext(), id.drive, parent)
        return Id(id.drive, path).toString()
    }

    /** What a drive cannot do becomes the exception Android expects, with a sentence for people. */
    private fun <T> drive(work: (DriveSession) -> T): T = try {
        work(session())
    } catch (e: DriveException) {
        throw FileNotFoundException(requireContext().getString(e.problem.text()))
    }

    private fun MatrixCursor.add(drive: String, entry: DriveEntry) {
        val common = Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
        newRow()
            .add(Document.COLUMN_DOCUMENT_ID, Id(drive, entry.path).toString())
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

        fun uri(drive: String, path: DrivePath) = DocumentsContract.buildDocumentUri(AUTHORITY, "$drive:$path")

        fun changed(context: Context, drive: String, folder: DrivePath) =
            context.contentResolver.notifyChange(DocumentsContract.buildChildDocumentsUri(AUTHORITY, "$drive:$folder"), null)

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
