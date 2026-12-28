package io.github.wi_wissen.goldfish.apps

import android.content.pm.PackageManager
import java.io.File
import java.io.IOException

/**
 * The folder Android/obb, where some large apps look for files that came beside the APK. Other apps cannot reach it. An
 * app that may install others can, but Android decides that when the process of the app starts.
 */
class ExtraFiles(private val packages: PackageManager, private val root: File) {
    /** Tries it, because nothing in Android tells whether this process already has the access. */
    fun canPlace(packageName: String): Boolean {
        if (!packages.canRequestPackageInstalls()) return false
        val folder = File(root, packageName)
        val existed = folder.isDirectory
        val probe = File(folder, ".guppy")
        return try {
            (existed || folder.mkdirs()) && probe.createNewFile() && probe.delete()
        } catch (_: IOException) {
            false
        } finally {
            if (!existed) folder.delete() // only if empty
        }
    }

    /** What an older version left there goes. Throws [IOException]. */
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
