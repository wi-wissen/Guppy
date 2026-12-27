package io.github.wi_wissen.goldfish.setup

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.Process
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.config.Arrangement
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.config.without
import io.github.wi_wissen.goldfish.graph
import io.github.wi_wissen.goldfish.store.Arranged
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.concurrent.thread

/**
 * `content read --uri content://io.github.wi_wissen.goldfish.home/layout`: what an admin has arranged by hand, for the
 * editor of the website (docs/SETUP-PROTOCOL.md). Only for the ADB shell, and only while an admin has opened USB debugging.
 */
class HomeProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val uid = Binder.getCallingUid()
        if (uid != Process.SHELL_UID && uid != Process.ROOT_UID) throw SecurityException("only the ADB shell may read this")
        val graph = requireContext().graph
        if (mode != "r" || uri.pathSegments != listOf("layout")) throw FileNotFoundException("only layout can be read")
        if (!graph.state.finished || !graph.policies.usbOpen) throw FileNotFoundException("USB debugging is not open")
        return pipe(graph.arrangement(graph.config.arranged(Arranged.IN_FORCE)).toBytes())
    }

    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0
}

/** The caller never holds a file of this app. */
internal fun pipe(content: ByteArray): ParcelFileDescriptor {
    val (source, sink) = ParcelFileDescriptor.createPipe()
    thread(name = "read") {
        try {
            ParcelFileDescriptor.AutoCloseOutputStream(sink).use { it.write(content) }
        } catch (_: IOException) {
            // the caller hung up
        }
    }
    return source
}

/** What goes to the website: apps that this tablet does not have are named beside it, not in it. */
internal fun AppGraph.arrangement(home: HomeLayout?): Arrangement {
    val own = context.packageName // stands there by itself
    val apps = home?.items.orEmpty().filter { "://" !in it }
    val names = catalog.startApps(apps - own, only = true).associate { it.packageName to it.label }
    val away = apps - names.keys
    val left = away.fold(home) { layout, app -> layout?.without(app) }
    return Arrangement(left?.takeIf { it.items.isNotEmpty() }, names, away - own)
}
