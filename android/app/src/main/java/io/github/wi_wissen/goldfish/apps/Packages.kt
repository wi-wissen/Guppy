package io.github.wi_wissen.goldfish.apps

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import io.github.wi_wissen.goldfish.admin.PolicyManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * An installed app or an APK file. [signers] are SHA-256 hashes of the certificates, lower case. [abis] are the
 * processor types a file has code for; empty: it runs on every one, or it is not known.
 */
data class PackageFacts(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val signers: Set<String>,
    val abis: Set<String> = emptySet(),
)

/** What the updater needs from Android, replaceable in tests. */
interface Packages {
    fun installed(packageName: String): PackageFacts?

    /** Null if the file is no complete, correctly signed APK. */
    fun inspect(apk: File): PackageFacts?

    /** Installs without asking, [parts] together with [apk]. Throws [InstallException]. */
    suspend fun install(apk: File, facts: PackageFacts, parts: List<File> = emptyList())

    /** The apps this app has installed, itself perhaps too. */
    fun installedByUs(): Set<String>

    /** Removes an app without asking. Throws [InstallException]. */
    suspend fun remove(packageName: String)
}

class InstallException(val status: Int) : IOException("installation refused, status $status")

class AndroidPackages(private val context: Context, private val policies: PolicyManager) : Packages {
    private val manager = context.packageManager

    override fun installed(packageName: String): PackageFacts? = try {
        manager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).facts()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    // Older versions check the signature of a file only when the older flag is set as well.
    @Suppress("DEPRECATION")
    @SuppressLint("PackageManagerGetSignatures") // both are read, and Android checks again itself
    override fun inspect(apk: File): PackageFacts? = manager
        .getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES)
        ?.facts()?.takeIf { it.signers.isNotEmpty() }?.copy(abis = ApkContents.abis(apk))

    @Suppress("DEPRECATION")
    private fun PackageInfo.facts(): PackageFacts {
        val info = signingInfo
        val certificates = when {
            info == null -> signatures
            info.hasMultipleSigners() -> info.apkContentsSigners
            else -> info.signingCertificateHistory // the current one and those it replaced
        }
        return PackageFacts(
            packageName = packageName,
            versionCode = longVersionCode,
            versionName = versionName.orEmpty(),
            signers = certificates.orEmpty().map { sha256(it.toByteArray()) }.toSet(),
        )
    }

    override suspend fun install(apk: File, facts: PackageFacts, parts: List<File>) = policies.whileInstallAllowed {
        withContext(Dispatchers.IO) { session(listOf(apk) + parts, facts) }
    }

    override fun installedByUs(): Set<String> = manager.getInstalledPackages(0).map { it.packageName }.filter {
        try {
            manager.getInstallSourceInfo(it).installingPackageName == context.packageName
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }.toSet()

    override suspend fun remove(packageName: String) = policies.whileRemovalAllowed {
        withContext(Dispatchers.IO) {
            answered("REMOVED.$packageName", packageName.hashCode()) { manager.packageInstaller.uninstall(packageName, it) }
        }
    }

    /** Waits for the answer Android sends to the [IntentSender] that [start] hands over. */
    private suspend fun answered(name: String, id: Int, start: (IntentSender) -> Unit) {
        val result = CompletableDeferred<Int>()
        val action = "${context.packageName}.$name"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                result.complete(intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE))
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val done = PendingIntent.getBroadcast(
                context,
                id,
                Intent(action).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or mutable,
            )
            start(done.intentSender)
            val status = withTimeoutOrNull(INSTALL_TIMEOUT_MS) { result.await() } ?: PackageInstaller.STATUS_FAILURE
            if (status != PackageInstaller.STATUS_SUCCESS) throw InstallException(status)
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    /** Android itself checks that all of them belong together: one package, one version, one signer. */
    private suspend fun session(apks: List<File>, facts: PackageFacts) {
        val installer = manager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(facts.packageName)
            setSize(apks.sumOf { it.length() })
            setInstallReason(PackageManager.INSTALL_REASON_POLICY)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        try {
            answered("INSTALLED.$id", id) { done ->
                installer.openSession(id).use { session ->
                    apks.forEachIndexed { at, apk ->
                        session.openWrite("$at.apk", 0, apk.length()).use { output ->
                            apk.inputStream().use { it.copyTo(output) }
                            session.fsync(output)
                        }
                    }
                    session.commit(done)
                }
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    companion object {
        private const val INSTALL_TIMEOUT_MS = 5 * 60_000L

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
