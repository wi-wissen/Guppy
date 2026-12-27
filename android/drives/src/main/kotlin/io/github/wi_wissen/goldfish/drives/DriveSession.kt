// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

import io.github.wi_wissen.goldfish.config.NetdriveService
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Makes a drive for an address. Tests put their own in. */
public fun interface DriveFactory {
    public fun create(url: String, credentials: Credentials): Drive

    public companion object {
        /** SMB and WebDAV. [client]: the app's own, for its trusted certificates and its sockets, which SMB uses too. */
        public fun network(client: OkHttpClient = OkHttpClient()): DriveFactory = DriveFactory { url, credentials ->
            val address = DriveAddress.of(url, credentials.user)
            if (address.scheme == "smb") SmbDrive(address, credentials, client.socketFactory) else WebDavDrive(address, credentials, client)
        }
    }
}

/** A drive of the signed-in person. [id] stays the same as long as netdrives.json does. */
public class SessionDrive internal constructor(
    public val id: String,
    public val name: String,
    /** The person's own drive, which keeps their "Darstellung". */
    public val personal: Boolean,
    /** Null for a drive that is connected. */
    public val problem: DriveProblem?,
    internal val drive: Drive?,
)

/**
 * The drives of one signed-in person. The password is in memory only, and is tried again nowhere once a
 * server has refused it. Ends with [signOut] or [abort]; a restart of the tablet always ends it.
 */
public class DriveSession private constructor(
    /** As typed, without the domain: the name shown on the start screen. */
    public val user: String,
    public val service: String,
    public val drives: List<SessionDrive>,
) {
    private val lock = ReentrantLock()
    private val idle = lock.newCondition()
    private var transfers = 0
    private var ending = false
    private var ended = false

    public val runningTransfers: Int get() = lock.withLock { transfers }

    /** Runs [work] with a drive. [signOut] waits for it. Throws CLOSED after the end, NOT_FOUND for another id. */
    public fun <T> use(id: String, work: (Drive) -> T): T {
        val drive = connected(id)
        begin()
        try {
            return work(drive)
        } finally {
            finish()
        }
    }

    private fun connected(id: String): Drive {
        val found = drives.firstOrNull { it.id == id } ?: throw DriveException(DriveProblem.NOT_FOUND, "no such drive")
        return found.drive ?: throw DriveException(found.problem ?: DriveProblem.UNREACHABLE)
    }

    /** An open file counts as a transfer until it is closed. */
    public fun open(id: String, path: DrivePath): DriveFile {
        val drive = connected(id)
        begin()
        try {
            val file = drive.open(path)
            return object : DriveFile by file {
                private var open = true
                override fun close() {
                    synchronized(this) {
                        if (!open) return
                        open = false
                    }
                    try {
                        file.close()
                    } finally {
                        finish()
                    }
                }
            }
        } catch (error: Throwable) {
            finish()
            throw error
        }
    }

    private fun begin(): Unit = lock.withLock {
        // What runs already may finish, and an open file may be read to its end. Nothing new begins.
        if (ended || ending) throw DriveException(DriveProblem.CLOSED)
        transfers++
    }

    private fun finish(): Unit = lock.withLock {
        transfers--
        idle.signalAll()
    }

    /**
     * Lets running transfers end, takes no new ones, then disconnects. False if they need longer than
     * [timeoutMillis]: the session goes on, and the person can wait or [abort].
     */
    public fun signOut(timeoutMillis: Long): Boolean {
        lock.withLock {
            if (ended) return true
            ending = true
            var left = TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
            while (transfers > 0) {
                if (left <= 0) {
                    ending = false
                    return false
                }
                left = idle.awaitNanos(left)
            }
            ended = true
        }
        disconnect()
        return true
    }

    /** Disconnects at once: the teacher has locked the drives, or the tablet is reset. */
    public fun abort() {
        lock.withLock {
            if (ended) return
            ended = true
        }
        disconnect()
    }

    private fun disconnect() = drives.forEach { quietly { it.drive?.close() } }

    override fun toString(): String = "DriveSession(${drives.size} drives)"

    public companion object {
        /**
         * Connects every drive of [service]. Overwrites [password]. If a server refuses the password, it is
         * tried on no further drive. Throws if no drive could be connected: [DriveProblem.SIGN_IN] if a
         * server refused, otherwise the problem of the first drive.
         */
        public fun signIn(
            service: NetdriveService,
            typed: String,
            password: CharArray,
            factory: DriveFactory,
            fallbackName: String,
        ): DriveSession {
            val connected = ArrayList<SessionDrive>()
            try {
                val shown = Credentials.of(typed, CharArray(0), null, smb = service.drives.any { it.url.startsWith("smb:") }).user
                if (shown.isEmpty()) throw DriveException(DriveProblem.SIGN_IN, "no user name")
                var refused = false
                service.drives.forEachIndexed { index, spec ->
                    val name = driveName(spec.name, shown, fallbackName)
                    if (refused) {
                        connected += SessionDrive("$index", name, spec.personal, DriveProblem.SIGN_IN, null)
                        return@forEachIndexed
                    }
                    var drive: Drive? = null
                    val problem = try {
                        Credentials.of(typed, password, service.domain, spec.url.startsWith("smb:")).use { credentials ->
                            // Two steps, so that a drive that fails to connect is closed below.
                            drive = factory.create(spec.url, credentials)
                            drive.connect()
                        }
                        null
                    } catch (error: DriveException) {
                        error.problem
                    }
                    if (problem != null) {
                        quietly { drive?.close() }
                        drive = null
                    }
                    refused = problem == DriveProblem.SIGN_IN
                    connected += SessionDrive("$index", name, spec.personal, problem, drive)
                }
                if (connected.none { it.drive != null }) {
                    throw DriveException(if (refused) DriveProblem.SIGN_IN else connected.firstOrNull()?.problem ?: DriveProblem.OTHER)
                }
                return DriveSession(shown, service.name, connected)
            } catch (error: Throwable) {
                connected.forEach { quietly { it.drive?.close() } }
                throw error
            } finally {
                password.fill('\u0000')
            }
        }
    }
}
