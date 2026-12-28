package io.github.wi_wissen.goldfish.files

import android.Manifest
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log

/**
 * Android's own file app (DocumentsUI), which shows our drives beside the storage of the tablet. It is part of Android,
 * but a maker can leave it out or put another one in its place, so it is looked for on each tablet, at every tap.
 */
class FileApp(private val context: Context) {
    private val packages = context.packageManager

    /** Null: this tablet has none that can open a drive. */
    val packageName: String? get() = find()?.packageName

    /** As the person knows it, "Dateien". */
    val label: String?
        get() = find()?.let {
            try {
                packages.getApplicationInfo(it.packageName, 0).loadLabel(packages).toString()
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }

    /** Only the app of Android itself has this permission, so no installed app can take the drives over. */
    private fun find(): ComponentName? = packages.queryIntentActivities(view(root("0")), 0).map { it.activityInfo }
        .firstOrNull {
            it.exported && it.permission == null &&
                packages.checkPermission(Manifest.permission.MANAGE_DOCUMENTS, it.packageName) == PackageManager.PERMISSION_GRANTED
        }?.let { ComponentName(it.packageName, it.name) }

    /**
     * Android's choice of pictures. From Android 15 on it is an app of its own; before that it is a part of the storage
     * for media, which every app needs and nobody may stop. There the accessibility service closes it.
     *
     * Also while it does not answer: its pages are off at first, and Android switches them on at some time after a start,
     * perhaps in the middle of an exam.
     */
    fun pictureChoosers(): Set<String> = setOf("com.android.photopicker", "com.google.android.photopicker").filterTo(mutableSetOf()) {
        try {
            packages.getApplicationInfo(it, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    /** The apps that let another app choose a file from them, such as a gallery. */
    fun givers(): Set<String> = listOf("image/*", "video/*", "audio/*", "*/*").flatMap { type ->
        listOf(Intent(Intent.ACTION_PICK).setType(type), Intent(Intent.ACTION_GET_CONTENT).setType(type))
    }.flatMap { packages.queryIntentActivities(it, 0) }.mapTo(mutableSetOf()) { it.activityInfo.packageName }

    /** [root]: from [FilesController.rootId]. False: the page of this app has to show the drive. */
    fun openDrive(root: String): Boolean = open(root(root))

    /** What is stored on the tablet itself. */
    fun openTablet(): Boolean = open(DocumentsContract.buildRootUri("com.android.externalstorage.documents", "primary"))

    private fun open(root: Uri): Boolean {
        val app = find()?.takeIf { mayOpen(it.packageName) } ?: return false
        return try {
            // Afresh: a window of the person before would come back with their folder.
            context.startActivity(view(root).setComponent(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            Log.w("Guppy", "file app not opened: ${e.javaClass.simpleName}")
            false
        }
    }

    /** In a kiosk Android refuses other apps with a message of its own instead of an exception. */
    private fun mayOpen(packageName: String): Boolean =
        context.getSystemService(ActivityManager::class.java).lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE ||
            context.getSystemService(DevicePolicyManager::class.java).isLockTaskPermitted(packageName)

    private fun root(drive: String) = DocumentsContract.buildRootUri(DriveDocumentsProvider.AUTHORITY, drive)

    private fun view(root: Uri) = Intent(Intent.ACTION_VIEW).setDataAndType(root, "vnd.android.document/root")

    companion object {
        /** Part of Android, where also questions about single pictures come from. Only its choice of pictures is closed. */
        val MEDIA_STORAGE = setOf("com.android.providers.media.module", "com.google.android.providers.media.module", "com.android.providers.media")

        /** By the name of the page: questions about single pictures come from the same part of Android and stay. */
        fun isPictureChooser(page: String?): Boolean =
            page != null && page.startsWith("com.android.") && page.contains(".photopicker.", ignoreCase = true)
    }
}
