// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

import java.io.File
import java.io.IOException
import java.time.Instant

/** What went wrong, in the kinds a person can be told. */
public enum class DriveProblem {
    /** Wrong user name or password, or an account that may not sign in. */
    SIGN_IN,

    /** No answer: no network, wrong address, server off. */
    UNREACHABLE,

    /** The certificate of the server is not trusted. */
    INSECURE,
    NOT_FOUND,
    DENIED,
    EXISTS,
    FULL,

    /** In use by someone else. */
    BUSY,

    /** Changed on the server since it was opened. */
    CHANGED,

    /** A name the drive cannot store. */
    BAD_NAME,

    /** Signed out, or the drives are locked. */
    CLOSED,
    OTHER,
}

/** The only exception a drive throws. The message is for logs: it never holds a password or a file name. */
public class DriveException(public val problem: DriveProblem, detail: String = "", cause: Throwable? = null) :
    IOException(if (detail.isEmpty()) problem.name else "${problem.name}: $detail", cause)

/**
 * A place on a drive, as its names from the root. Every name is checked, so a path never leaves the drive,
 * wherever the names come from.
 */
public class DrivePath private constructor(public val names: List<String>) {
    public val isRoot: Boolean get() = names.isEmpty()
    public val name: String get() = names.lastOrNull().orEmpty()
    public val parent: DrivePath? get() = if (isRoot) null else DrivePath(names.dropLast(1))

    /** Throws [DriveProblem.BAD_NAME] for a name that is none. */
    public fun child(name: String): DrivePath {
        if (!isName(name)) throw DriveException(DriveProblem.BAD_NAME)
        return DrivePath(names + name)
    }

    public fun startsWith(other: DrivePath): Boolean =
        names.size >= other.names.size && names.subList(0, other.names.size) == other.names

    override fun equals(other: Any?): Boolean = other is DrivePath && names == other.names
    override fun hashCode(): Int = names.hashCode()

    /** For the names of documents: "a/b". No name contains a slash. */
    override fun toString(): String = names.joinToString("/")

    public companion object {
        public val ROOT: DrivePath = DrivePath(emptyList())
        private const val MAX_NAME_BYTES = 255

        /** Reads [toString] back. */
        public fun parse(text: String): DrivePath =
            if (text.isEmpty()) ROOT else text.split('/').fold(ROOT) { path, name -> path.child(name) }

        public fun isName(name: String): Boolean =
            name.isNotEmpty() && name != "." && name != ".." && name.toByteArray().size <= MAX_NAME_BYTES &&
                name.none { it == '/' || it == '\\' || it.isISOControl() } &&
                // Half of a character pair cannot be sent.
                Charsets.UTF_8.newEncoder().canEncode(name)
    }
}

public data class DriveEntry(
    val path: DrivePath,
    val isFolder: Boolean,
    /** 0 for folders, -1 where the server does not say. */
    val size: Long,
    val modified: Instant?,
    /** Changes with the content. Compared only by the drive itself. */
    val version: String?,
) {
    val name: String get() = path.name
}

/** An open file. Reads from any place; one thread at a time. */
public interface DriveFile : AutoCloseable {
    public val entry: DriveEntry

    /** Reads up to [length] bytes at [position]; 0 only at the end of the file. */
    public fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int

    override fun close()
}

/**
 * One network drive of a signed-in person. Blocking, safe to use from several threads. Everything throws
 * only [DriveException].
 */
public interface Drive : AutoCloseable {
    /** Signs in and looks at the root. Tries the password exactly once. */
    public fun connect()

    public fun stat(path: DrivePath): DriveEntry

    /** The content of a folder, in no order. Names a path cannot hold are left out. */
    public fun list(folder: DrivePath): List<DriveEntry>

    public fun open(path: DrivePath): DriveFile

    /**
     * Stores [source] as [path], completely or not at all. [replacing] is the entry the content was made
     * from: if the file on the server has changed since, [DriveProblem.CHANGED]. Null: a new file, and
     * [DriveProblem.EXISTS] if there is one.
     */
    public fun write(path: DrivePath, source: File, replacing: DriveEntry?): DriveEntry

    public fun createFolder(path: DrivePath)

    /** Deletes a file, or a folder with everything in it. */
    public fun delete(path: DrivePath)

    /** Moves or renames. Never replaces: [DriveProblem.EXISTS]. */
    public fun move(from: DrivePath, to: DrivePath)

    /** Ends the connection and forgets the password. */
    override fun close()
}

/** For the end of something: a failure there changes nothing any more. */
internal inline fun quietly(action: () -> Unit) {
    try {
        action()
    } catch (_: Exception) {
        // nothing is left to do
    }
}
