package io.github.wi_wissen.goldfish

import android.Manifest
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Process
import android.os.UserManager
import android.provider.Settings
import io.github.wi_wissen.goldfish.admin.AdminReceiver
import io.github.wi_wissen.goldfish.admin.OwnRight
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.ServerSocket

/** A trial, not for main: what further users of Android would mean for Guppy. Every answer says what Android said. */
class E2eUsersReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        context.graph.scope.launch {
            pending.setResult(1, runCatching { run(context, intent) }.getOrElse { said(it) }, null)
            pending.finish()
        }
    }

    private fun said(e: Throwable) = "${e.javaClass.simpleName}: ${e.message}"

    private suspend fun run(context: Context, intent: Intent): String {
        val policy = context.getSystemService(DevicePolicyManager::class.java)
        val admin = ComponentName(context, AdminReceiver::class.java)
        val users = context.getSystemService(UserManager::class.java)
        val own = context.packageName
        fun other() = policy.getSecondaryUsers(admin).last()
        when (intent.getStringExtra("do")) {
            "create" -> {
                policy.setAffiliationIds(admin, setOf("school"))
                return policy.createAndManageUser(admin, intent.getStringExtra("name")!!, admin, null, DevicePolicyManager.SKIP_SETUP_WIZARD).toString()
            }
            "switch" -> return policy.switchUser(admin, if (intent.hasExtra("main")) null else other()).toString()
            "background" -> return policy.startUserInBackground(admin, other()).toString()
            "stop" -> return policy.stopUser(admin, other()).toString()
            "remove" -> return policy.removeUser(admin, other()).toString()
            "logout" -> return policy.logoutUser(admin).toString()
            "capture" -> return "probe=${context.graph.capture.probe()} running=${context.graph.capture.isRunning} received=${context.graph.capture.received}"
            "accessibility" -> { // as the app does it, with the right the installer gives over USB
                val name = ComponentName(context, GuppyAccessibilityService::class.java).flattenToString()
                Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, name)
                Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                return "written"
            }
            "password" -> {
                val token = ByteArray(32) { 7 }
                val set = policy.setResetPasswordToken(admin, token)
                val active = policy.isResetPasswordTokenActive(admin)
                return "token=$set active=$active password=${active && policy.resetPasswordWithToken(admin, intent.getStringExtra("password"), token, 0)}"
            }
            "pinned" -> {
                context.startActivity(
                    Intent(context, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    ActivityOptions.makeBasic().setLockTaskEnabled(true).toBundle(),
                )
                return "started"
            }
        }
        val answer = JSONObject()
        fun put(name: String, value: () -> Any?) = answer.put(name, runCatching(value).getOrElse(::said).toString())
        if (intent.getStringExtra("do") == "join") {
            val app = intent.getStringExtra("package")!!
            put("affiliation") { policy.setAffiliationIds(admin, setOf("school")) }
            put("profile name") { policy.setProfileName(admin, "Guppy") }
            put("home") {
                val filter = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT) }
                policy.addPersistentPreferredActivity(admin, filter, ComponentName(context, HomeActivity::class.java))
            }
            put("lock task") { policy.setLockTaskPackages(admin, arrayOf(own)) }
            put("lock task features") { policy.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_NONE) }
            put("install existing") { policy.installExistingPackage(admin, app) }
            put("hide app") { policy.setApplicationHidden(admin, app, true) && policy.setApplicationHidden(admin, app, false) }
            put("suspend app") { policy.setPackagesSuspended(admin, arrayOf(app), true).size to policy.setPackagesSuspended(admin, arrayOf(app), false).size }
            put("grant") {
                policy.setPermissionGrantState(admin, own, Manifest.permission.POST_NOTIFICATIONS, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)
            }
            for (rule in listOf(
                UserManager.DISALLOW_INSTALL_APPS, UserManager.DISALLOW_CONFIG_WIFI, UserManager.DISALLOW_ADD_USER, UserManager.DISALLOW_FACTORY_RESET,
                UserManager.DISALLOW_SAFE_BOOT, UserManager.DISALLOW_DEBUGGING_FEATURES, UserManager.DISALLOW_USB_FILE_TRANSFER,
                UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA, UserManager.DISALLOW_MODIFY_ACCOUNTS, UserManager.DISALLOW_AIRPLANE_MODE,
            )) put(rule) {
                policy.addUserRestriction(admin, rule)
                users.hasUserRestriction(rule).also { policy.clearUserRestriction(admin, rule) }
            }
            put("status bar off") { policy.setStatusBarDisabled(admin, true).also { policy.setStatusBarDisabled(admin, false) } }
            put("keyguard off") { policy.setKeyguardDisabled(admin, true) }
            put("vpn") { policy.setAlwaysOnVpnPackage(admin, own, true).also { policy.setAlwaysOnVpnPackage(admin, null, false) } }
            put("global setting") { policy.setGlobalSetting(admin, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, "0") }
        }
        put("user") { Process.myUid() / 100_000 }
        put("device owner") { policy.isDeviceOwnerApp(own) }
        put("profile owner") { policy.isProfileOwnerApp(own) }
        put("affiliated") { policy.isAffiliatedUser }
        put("others") { policy.getSecondaryUsers(admin).size }
        put("several users") { UserManager.supportsMultipleUsers() }
        put("unlocked") { users.isUserUnlocked }
        put("may lock task") { policy.isLockTaskPermitted(own) }
        put("lock task now") { context.getSystemService(ActivityManager::class.java).lockTaskModeState }
        put("secure settings") { context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED }
        put("missing rights") { OwnRight.entries.filterNot(context.graph.control::holds) }
        put("service") { GuppyAccessibilityService.instance.value != null }
        put("finished") { context.graph.state.finished }
        put("home app") {
            context.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        }
        put("port") { ServerSocket(47100).use { "free" } }
        return answer.toString()
    }
}
