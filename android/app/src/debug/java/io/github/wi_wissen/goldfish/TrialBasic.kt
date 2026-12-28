package io.github.wi_wissen.goldfish

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import io.github.wi_wissen.goldfish.admin.AdminReceiver

/** Trial only, never for main: what a device owner can set for the basic apps. */
fun trialBasic(context: Context, intent: Intent): String {
    val dpm = context.getSystemService(DevicePolicyManager::class.java)
    val admin = ComponentName(context, AdminReceiver::class.java)
    val packages = context.packageManager
    val app = intent.getStringExtra("package").orEmpty()
    fun wanted() = Intent(intent.getStringExtra("action")).apply {
        intent.getStringExtra("category")?.let(::addCategory)
        val data = intent.getStringExtra("data")?.let(Uri::parse)
        val type = intent.getStringExtra("type")
        if (data != null && type != null) setDataAndType(data, type) else if (type != null) setType(type) else if (data != null) setData(data)
    }
    return when (intent.getStringExtra("op")) {
        "grant" -> packages.getPackageInfo(app, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().filter {
            runCatching { packages.getPermissionInfo(it, 0).protection == PermissionInfo.PROTECTION_DANGEROUS }.getOrDefault(false)
        }.joinToString {
            val done = runCatching { dpm.setPermissionGrantState(admin, app, it, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED) }
            it.substringAfterLast('.') + "=" + done.getOrElse { e -> e.javaClass.simpleName }
        }
        "who" -> wanted().let { asked ->
            val all = packages.queryIntentActivities(asked, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo.packageName }.distinct()
            "${packages.resolveActivity(asked, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName} of $all"
        }
        "prefer" -> {
            val asked = wanted().setPackage(app)
            val found = packages.resolveActivity(asked, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo ?: return "nothing in $app"
            val filter = IntentFilter(asked.action).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                intent.getStringExtra("category")?.let(::addCategory)
                intent.getStringExtra("filter")?.let(::addDataType)
                intent.getStringExtra("schemes")?.split(',')?.forEach(::addDataScheme)
            }
            dpm.addPersistentPreferredActivity(admin, filter, ComponentName(found.packageName, found.name))
            found.name
        }
        // The keyboard: as device owner, and with the right that only the installer over USB can give.
        "secure" -> runCatching { dpm.setSecureSetting(admin, app, intent.getStringExtra("value")); "ok" }.getOrElse { it.toString() }
        "write" -> runCatching { android.provider.Settings.Secure.putString(context.contentResolver, app, intent.getStringExtra("value")).toString() }.getOrElse { it.toString() }
        "permit" -> runCatching { dpm.setPermittedInputMethods(admin, app.split(',').filter(String::isNotEmpty).ifEmpty { null }).toString() }.getOrElse { it.toString() }
        "clear" -> kotlinx.coroutines.runBlocking { context.graph.control.clearAppData(app) }.toString()
        "imes" -> context.getSystemService(android.view.inputmethod.InputMethodManager::class.java).run {
            "installed " + inputMethodList.joinToString { it.id } + "; enabled " + enabledInputMethodList.joinToString { it.id + ' ' + getEnabledInputMethodSubtypeList(it, true).map { sub -> sub.languageTag.ifEmpty { sub.locale } } }
        }
        "restrict" -> dpm.setApplicationRestrictions(admin, app, android.os.Bundle().apply { putBoolean(intent.getStringExtra("value"), true) }).let { "ok" }
        "copy" -> context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("", app)).let { "ok" }
        "copied" -> "[${context.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text}]"
        "unprefer" -> { dpm.clearPackagePersistentPreferredActivities(admin, app); "ok" }
        "hide" -> dpm.setApplicationHidden(admin, app, intent.getBooleanExtra("on", true)).toString()
        "updates" -> context.graph.updater.status.value.toString()
        else -> "?"
    }
}
