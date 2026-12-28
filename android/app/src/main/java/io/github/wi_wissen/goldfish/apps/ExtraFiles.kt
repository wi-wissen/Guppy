package io.github.wi_wissen.goldfish.apps

import android.content.ContentProvider
import android.content.ContentProviderClient
import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import android.os.DeadObjectException
import android.os.Environment
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** The files that came beside the APK, where the app looks for them: Android/obb. */
interface ExtraFiles {
    /** Before the app is installed: may Guppy, and is there room for [bytes]? */
    suspend fun canPlace(packageName: String, bytes: Long): Boolean

    /** What an older version left there goes. Throws [IOException]. */
    suspend fun place(packageName: String, extras: List<ExtraFile>)
}

/** Works only in a process that may write to [root]. */
class ExtraFolder(private val root: File) {
    /** Tries it, because nothing in Android tells whether this process has the access. */
    fun canPlace(packageName: String, bytes: Long): Boolean {
        val folder = File(root, packageName)
        val existed = folder.isDirectory
        val probe = File(folder, ".guppy")
        return try {
            (existed || folder.mkdirs()) && probe.createNewFile() && probe.delete() && folder.usableSpace > bytes
        } catch (_: IOException) {
            false
        } finally {
            if (!existed) folder.delete() // only if empty
        }
    }

    fun place(packageName: String, extras: List<ExtraFile>) {
        val folder = File(root, packageName)
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("no folder for extra files")
        val names = extras.map { it.name }
        folder.listFiles { file -> file.name.endsWith(".obb") && file.name !in names }?.forEach(File::delete)
        for (extra in extras) {
            val target = File(folder, extra.name)
            val copy = File(folder, extra.name + ".part")
            try {
                extra.file.copyTo(copy, overwrite = true)
                if (copy.length() != extra.file.length() || !copy.renameTo(target)) throw IOException("extra file incomplete")
            } finally {
                copy.delete()
            }
        }
    }
}

/**
 * Other apps cannot reach Android/obb. An app that may install apps can, but Android looks at that when a process of the
 * app starts, and the ban on unknown sources takes the right away. So a process of its own does the work while the ban is
 * lifted ([allowed]), and ends afterwards. Tried on Android 11 and 16. Nobody can use the gap: installing stays forbidden
 * for everybody by a rule of its own.
 */
class ApartExtraFiles(private val resolver: ContentResolver, private val allowed: suspend (suspend () -> Bundle) -> Bundle) : ExtraFiles {
    override suspend fun canPlace(packageName: String, bytes: Long): Boolean = try {
        ask(ExtraFilesProvider.CAN, packageName, Bundle().apply { putLong(ExtraFilesProvider.BYTES, bytes) })
        true
    } catch (_: IOException) {
        false
    }

    override suspend fun place(packageName: String, extras: List<ExtraFile>) {
        ask(
            ExtraFilesProvider.PLACE, packageName,
            Bundle().apply {
                putStringArray(ExtraFilesProvider.NAMES, extras.map { it.name }.toTypedArray())
                putStringArray(ExtraFilesProvider.FILES, extras.map { it.file.path }.toTypedArray())
            },
        )
    }

    private suspend fun ask(method: String, packageName: String, more: Bundle) {
        val answer = allowed {
            withContext(Dispatchers.IO) {
                call(method, packageName, more) ?: run { // the process of the question before was just ending
                    delay(1_000)
                    call(method, packageName, more)
                } ?: throw IOException("no answer")
            }
        }
        answer.getString(ExtraFilesProvider.PROBLEM)?.let { throw IOException(it) }
    }

    /** "Unstable": Android would end this process with the other one otherwise. */
    private fun call(method: String, packageName: String, more: Bundle): Bundle? {
        val client: ContentProviderClient = resolver.acquireUnstableContentProviderClient(ExtraFilesProvider.AUTHORITY) ?: return null
        val answer = client.use {
            try {
                it.call(method, packageName, more)
            } catch (_: DeadObjectException) {
                null
            }
        }
        answer?.getInt(ExtraFilesProvider.PROCESS)?.takeIf { it > 0 && it != Process.myPid() }?.let(Process::killProcess)
        return answer
    }
}

/** The other side of [ApartExtraFiles], in its own process and only for Guppy itself. */
class ExtraFilesProvider : ContentProvider() {
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val folder = ExtraFolder(File(Environment.getExternalStorageDirectory(), "Android/obb"))
        val problem = try {
            val packageName = requireNotNull(arg)
            val more = requireNotNull(extras)
            when (method) {
                CAN -> if (folder.canPlace(packageName, more.getLong(BYTES))) null else "no access"
                PLACE -> null.also {
                    val names = requireNotNull(more.getStringArray(NAMES))
                    folder.place(packageName, names.zip(requireNotNull(more.getStringArray(FILES))) { name, file -> ExtraFile(name, File(file)) })
                }
                else -> "unknown"
            }
        } catch (e: IOException) {
            e.javaClass.simpleName
        } catch (e: RuntimeException) {
            e.javaClass.simpleName
        }
        return Bundle().apply {
            putInt(PROCESS, Process.myPid())
            putString(PROBLEM, problem)
        }
    }

    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, arguments: Array<String>?, order: String?) = null
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, arguments: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, arguments: Array<String>?) = 0

    companion object {
        const val AUTHORITY = "io.github.wi_wissen.goldfish.extras"
        const val CAN = "can"
        const val PLACE = "place"
        const val BYTES = "bytes"
        const val NAMES = "names"
        const val FILES = "files"
        const val PROCESS = "process"
        const val PROBLEM = "problem"
    }
}
