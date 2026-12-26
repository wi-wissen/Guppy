package io.github.wi_wissen.goldfish.setup

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import io.github.wi_wissen.goldfish.BuildConfig
import io.github.wi_wissen.goldfish.graph
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.Phaser
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread

/**
 * `content write --uri content://io.github.wi_wissen.goldfish.setup/<file>` and
 * `content read --uri …/status`. Only the ADB shell and root get in, and only until the finish.
 */
class SetupProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        enforceShell()
        val graph = requireContext().graph
        if (graph.state.finished) throw FileNotFoundException("the setup is finished")
        val name = uri.pathSegments.singleOrNull() ?: throw FileNotFoundException("unknown name")
        return when (mode) {
            "r" -> {
                if (name != "status") throw FileNotFoundException("only status can be read")
                read(statusJson().toByteArray())
            }
            "w", "wt" -> {
                if (!SetupStore.accepts(name)) throw FileNotFoundException("unknown name")
                write(name, graph.setupStore)
            }
            else -> throw FileNotFoundException("mode not supported")
        }
    }

    private fun enforceShell() {
        val uid = Binder.getCallingUid()
        if (uid != Process.SHELL_UID && uid != Process.ROOT_UID) {
            throw SecurityException("only the ADB shell may set up this tablet")
        }
    }

    private fun statusJson(): String {
        awaitWrites()
        val graph = requireContext().graph
        return SetupStatus.toJson(
            BuildConfig.VERSION_NAME,
            BuildConfig.VERSION_CODE,
            graph.rights(),
            graph.state.finished,
            graph.setupStore.problems(),
        )
    }

    /** A pipe, so that the caller never holds a file of this app and the size stays limited. */
    private fun read(content: ByteArray): ParcelFileDescriptor {
        val (source, sink) = ParcelFileDescriptor.createPipe()
        thread(name = "setup-read") {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(sink).use { it.write(content) }
            } catch (_: IOException) {
                // the caller hung up
            }
        }
        return source
    }

    private fun write(name: String, store: SetupStore): ParcelFileDescriptor {
        val (source, sink) = ParcelFileDescriptor.createPipe()
        writes.register()
        thread(name = "setup-write") {
            try {
                ParcelFileDescriptor.AutoCloseInputStream(source).use { store.write(name, it) }
            } catch (e: Exception) {
                Log.w("Guppy", "setup file not stored: ${e.javaClass.simpleName}")
            } finally {
                writes.arriveAndDeregister()
            }
        }
        return sink
    }

    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0

    companion object {
        private val writes = object : Phaser(1) {
            override fun onAdvance(phase: Int, registeredParties: Int) = false
        }

        /** `content write` ends before its last bytes are stored. Status and finish wait for them. */
        fun awaitWrites() {
            try {
                writes.awaitAdvanceInterruptibly(writes.arrive(), 10, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                Log.w("Guppy", "a setup file is still being written")
            }
        }
    }
}
