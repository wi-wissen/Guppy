// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileAllInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.session.SMB2GuestSigningRequiredException
import com.hierynomus.smbj.share.DiskEntry
import com.hierynomus.smbj.share.DiskShare
import java.io.File
import java.io.IOException
import java.util.EnumSet
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import com.hierynomus.smbj.share.File as SmbFile

/** A share of a Windows or Samba server: SMB 2.1 to 3.1.1, always signed, never as a guest. */
internal class SmbDrive(private val address: DriveAddress, credentials: Credentials, sockets: SocketFactory) : Drive {
    private val credentials = credentials.copy()
    private val client = SMBClient(
        SmbConfig.builder()
            .withDialects(SMB2Dialect.SMB_3_1_1, SMB2Dialect.SMB_3_0_2, SMB2Dialect.SMB_3_0, SMB2Dialect.SMB_2_1)
            // Nobody on the way can change a file, and a server cannot answer a wrong password with a guest.
            .withSigningRequired(true)
            // Encrypts where the server can.
            .withEncryptData(true)
            // The one of Java knows no time limit for the connection, the one of the library has one.
            .apply { if (sockets !== SocketFactory.getDefault()) withSocketFactory(sockets) }
            .withTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .withSoTimeout(TIMEOUT_SECONDS * 2, TimeUnit.SECONDS)
            .build(),
    )
    private var share: DiskShare? = null
    private var closed = false

    /** The part of the address behind the share. */
    private val base = address.folders.drop(1)

    override fun connect() {
        val root = stat(DrivePath.ROOT)
        if (!root.isFolder) throw DriveException(DriveProblem.NOT_FOUND, "no folder")
    }

    @Synchronized
    private fun share(): DiskShare {
        if (closed) throw DriveException(DriveProblem.CLOSED)
        share?.takeIf { it.isConnected && it.treeConnect.session.connection.isConnected }?.let { return it }
        val name = address.folders.firstOrNull() ?: throw DriveException(DriveProblem.NOT_FOUND, "no share in the address")
        val connection = client.connect(address.host, address.port ?: SMBClient.DEFAULT_PORT)
        try {
            val password = credentials.password()
            val session = try {
                connection.authenticate(AuthenticationContext(credentials.user, password, credentials.domain))
            } finally {
                password.fill('\u0000')
            }
            if (session.isGuest || session.isAnonymous) throw DriveException(DriveProblem.SIGN_IN, "guest")
            val connected = session.connectShare(name) as? DiskShare
                ?: throw DriveException(DriveProblem.NOT_FOUND, "no disk share")
            share = connected
            return connected
        } catch (error: Exception) {
            quietly { connection.close(true) }
            throw error
        }
    }

    private fun drop() = synchronized(this) {
        quietly { share?.treeConnect?.session?.connection?.close(true) }
        share = null
    }

    /**
     * Runs [work] on the share. A connection the server has ended meanwhile is made once more, but only for
     * work that can be [repeated].
     */
    private fun <T> run(repeated: Boolean = true, work: (DiskShare) -> T): T {
        val had = synchronized(this) { share != null }
        try {
            return work(share())
        } catch (error: Exception) {
            val problem = translate(error)
            if (problem.problem == DriveProblem.UNREACHABLE) {
                drop()
                if (had && repeated) {
                    return try {
                        work(share())
                    } catch (again: Exception) {
                        throw translate(again)
                    }
                }
            }
            throw problem
        }
    }

    private fun remote(path: DrivePath) = (base + path.names).joinToString("\\")

    private fun child(folder: DrivePath, name: String): String =
        remote(folder).let { if (it.isEmpty()) name else "$it\\$name" }

    override fun stat(path: DrivePath): DriveEntry = run { entry(path, it.getFileInformation(remote(path))) }

    private fun entry(path: DrivePath, info: FileAllInformation): DriveEntry {
        val folder = info.standardInformation.isDirectory
        return entry(path, folder, info.standardInformation.endOfFile, info.basicInformation.lastWriteTime.toInstant())
    }

    private fun entry(path: DrivePath, folder: Boolean, size: Long, modified: java.time.Instant) = DriveEntry(
        path, folder, if (folder) 0 else size, modified, if (folder) null else "$size-${modified.toEpochMilli()}",
    )

    override fun list(folder: DrivePath): List<DriveEntry> = run { share ->
        share.list(remote(folder)).mapNotNull {
            // Unfinished uploads of any Guppy tablet are nobody's business.
            if (!DrivePath.isName(it.fileName) || it.fileName.startsWith(TEMPORARY)) return@mapNotNull null
            val isFolder = it.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
            entry(folder.child(it.fileName), isFolder, it.endOfFile, it.lastWriteTime.toInstant())
        }
    }

    override fun open(path: DrivePath): DriveFile = run { share ->
        val file = share.openFile(
            remote(path), EnumSet.of(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN, null,
        )
        try {
            OpenFile(entry(path, file.fileInformation), file)
        } catch (error: Exception) {
            quietly { file.close() }
            throw error
        }
    }

    private inner class OpenFile(override val entry: DriveEntry, private val file: SmbFile) : DriveFile {
        override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int = try {
            // -1 at the end
            if (length == 0) 0 else file.read(buffer, position, offset, length).coerceAtLeast(0)
        } catch (error: Exception) {
            throw translate(error)
        }

        override fun close() {
            quietly { file.close() }
        }
    }

    override fun write(path: DrivePath, source: File, replacing: DriveEntry?): DriveEntry = run(repeated = false) { share ->
        val folder = path.parent ?: throw DriveException(DriveProblem.BAD_NAME)
        val target = remote(path)
        checkUnchanged(share, path, replacing)
        val temporary = child(folder, "$TEMPORARY${UUID.randomUUID()}")
        var stored = false
        val file = share.openFile(
            temporary, EnumSet.of(AccessMask.GENERIC_WRITE, AccessMask.DELETE), null, EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ),
            SMB2CreateDisposition.FILE_CREATE, EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
        )
        try {
            source.inputStream().use { input ->
                val buffer = ByteArray(BLOCK)
                var position = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    var written = 0
                    while (written < count) written += file.write(buffer, position + written, written, count - written).toInt()
                    position += count
                }
            }
            file.flush()
            checkUnchanged(share, path, replacing)
            file.rename(target, replacing != null)
            stored = true
        } finally {
            if (!stored) quietly { file.deleteOnClose() }
            file.close()
        }
        entry(path, share.getFileInformation(target))
    }

    /** The file as it was when it was opened, or none. */
    private fun checkUnchanged(share: DiskShare, path: DrivePath, replacing: DriveEntry?) {
        val now = try {
            entry(path, share.getFileInformation(remote(path)))
        } catch (error: SMBApiException) {
            if (translate(error).problem != DriveProblem.NOT_FOUND) throw error
            null
        }
        if (replacing == null) {
            if (now != null) throw DriveException(DriveProblem.EXISTS)
        } else if (now == null || now.version != replacing.version) {
            throw DriveException(DriveProblem.CHANGED)
        }
    }

    override fun createFolder(path: DrivePath) {
        run(repeated = false) { it.mkdir(remote(path)) }
    }

    override fun delete(path: DrivePath) {
        if (path.isRoot) throw DriveException(DriveProblem.DENIED)
        run(repeated = false) { share ->
            FolderRemoval(object : FolderRemoval.Share {
                override fun list(folder: String) = share.list(folder).map { item(it.fileName, it.fileAttributes, it.fileId) }

                override fun look(name: String) = openItself(share, name).use {
                    val info = it.fileInformation
                    item(name.substringAfterLast('\\'), info.basicInformation.fileAttributes, info.internalInformation.indexNumber)
                }

                override fun delete(name: String) = openItself(share, name).use(DiskEntry::deleteOnClose)
            }).remove(remote(path))
        }
    }

    private fun item(name: String, attributes: Long, id: Long) = FolderRemoval.Item(
        name,
        isFolder = attributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L,
        isLink = attributes and FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value != 0L,
        id,
    )

    /** Opens a link itself, not what it points to. */
    private fun openItself(share: DiskShare, name: String): DiskEntry = share.open(
        name, EnumSet.of(AccessMask.DELETE, AccessMask.FILE_READ_ATTRIBUTES), null, SMB2ShareAccess.ALL,
        SMB2CreateDisposition.FILE_OPEN, EnumSet.of(SMB2CreateOptions.FILE_OPEN_REPARSE_POINT),
    )

    override fun move(from: DrivePath, to: DrivePath) {
        if (from.isRoot || to.isRoot) throw DriveException(DriveProblem.DENIED)
        run(repeated = false) { share ->
            openItself(share, remote(from)).use { it.rename(remote(to), false) }
        }
    }

    override fun close() {
        synchronized(this) {
            closed = true
            drop()
        }
        credentials.close()
        quietly { client.close() }
    }

    companion object {
        const val TEMPORARY = ".~guppy-"
        private const val TIMEOUT_SECONDS = 20L
        private const val BLOCK = 256 * 1024

        private val PROBLEMS = mapOf(
            DriveProblem.SIGN_IN to setOf(
                NtStatus.STATUS_LOGON_FAILURE, NtStatus.STATUS_PASSWORD_EXPIRED, NtStatus.STATUS_ACCOUNT_DISABLED,
                NtStatus.STATUS_LOGON_TYPE_NOT_GRANTED,
            ),
            DriveProblem.NOT_FOUND to setOf(
                NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.STATUS_NO_SUCH_FILE,
                NtStatus.STATUS_BAD_NETWORK_NAME, NtStatus.STATUS_NOT_A_DIRECTORY, NtStatus.STATUS_DELETE_PENDING,
            ),
            DriveProblem.DENIED to setOf(
                NtStatus.STATUS_ACCESS_DENIED, NtStatus.STATUS_FILE_IS_A_DIRECTORY, NtStatus.STATUS_DIRECTORY_NOT_EMPTY,
            ),
            DriveProblem.EXISTS to setOf(NtStatus.STATUS_OBJECT_NAME_COLLISION),
            DriveProblem.FULL to setOf(NtStatus.STATUS_DISK_FULL),
            DriveProblem.BUSY to setOf(NtStatus.STATUS_SHARING_VIOLATION),
            DriveProblem.BAD_NAME to setOf(NtStatus.STATUS_OBJECT_NAME_INVALID),
            // A session the server has forgotten: a new connection helps.
            DriveProblem.UNREACHABLE to setOf(
                NtStatus.STATUS_USER_SESSION_DELETED, NtStatus.STATUS_NETWORK_NAME_DELETED,
                NtStatus.STATUS_NETWORK_SESSION_EXPIRED, NtStatus.STATUS_IO_TIMEOUT,
            ),
        )

        // The numbers smbj has no name for: locked out, hours, workstation, password must change, quota.
        private val SIGN_IN_CODES = setOf(0xC0000234, 0xC000006F, 0xC0000070, 0xC0000193, 0xC0000224, 0xC000006E)
        private val FULL_CODES = setOf(0xC0000044, 0xC0000802)

        fun translate(error: Throwable): DriveException {
            val chain = generateSequence(error) { it.cause }.take(8).toList()
            chain.firstNotNullOfOrNull { it as? DriveException }?.let { return it }
            // The server did not accept the person and made a guest of them.
            if (chain.any { it is SMB2GuestSigningRequiredException }) return DriveException(DriveProblem.SIGN_IN, "guest", error)
            chain.firstNotNullOfOrNull { it as? SMBApiException }?.let { api ->
                val code = api.statusCode and 0xFFFFFFFFL
                val problem = when {
                    code in SIGN_IN_CODES -> DriveProblem.SIGN_IN
                    code in FULL_CODES -> DriveProblem.FULL
                    else -> PROBLEMS.entries.firstOrNull { api.status in it.value }?.key ?: DriveProblem.OTHER
                }
                return DriveException(problem, "0x%08X".format(code), error)
            }
            // Everything else smbj throws comes from the connection.
            val broken = chain.any { it is IOException || it is SMBRuntimeException || it is java.util.concurrent.TimeoutException }
            return DriveException(if (broken) DriveProblem.UNREACHABLE else DriveProblem.OTHER, error.javaClass.simpleName, error)
        }
    }
}
