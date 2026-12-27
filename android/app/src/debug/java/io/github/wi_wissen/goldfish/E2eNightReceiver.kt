package io.github.wi_wissen.goldfish

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.app.UiModeManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.notification.Condition
import android.service.notification.ZenDeviceEffects

/** Trial only: which way to Android's own dark theme is open to a device owner. */
class E2eNightReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val modes = context.getSystemService(UiModeManager::class.java)
        val on = intent.getBooleanExtra("on", true)
        val mode = if (on) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO
        val answer = runCatching {
            when (intent.getStringExtra("do")) {
                "api" -> modes.setNightMode(mode)
                "secure" -> check(Settings.Secure.putInt(context.contentResolver, "ui_night_mode", mode))
                "car" -> { modes.enableCarMode(0); modes.disableCarMode(0) }
                "zen" -> zen(context, on)
            }
            "ok"
        }.getOrElse { it.toString() }
        setResult(1, "$answer mode=${modes.nightMode} dark=${Resources.getSystem().configuration.uiMode and 0x30 == 0x20} app=${context.resources.configuration.uiMode and 0x30 == 0x20}", null)
    }

    private fun zen(context: Context, on: Boolean) {
        check(Build.VERSION.SDK_INT >= 35) { "Android 15 and later" }
        val manager = context.getSystemService(NotificationManager::class.java)
        val uri = Uri.parse("condition://${context.packageName}/night")
        val id = manager.automaticZenRules.entries.find { it.value.conditionId == uri }?.key ?: manager.addAutomaticZenRule(
            AutomaticZenRule.Builder("Dark theme", uri)
                .setConfigurationActivity(ComponentName(context, SettingsActivity::class.java))
                .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                .setDeviceEffects(ZenDeviceEffects.Builder().setShouldUseNightMode(true).build())
                .setManualInvocationAllowed(false)
                .build(),
        )
        manager.setAutomaticZenRuleState(id, Condition(uri, "", if (on) Condition.STATE_TRUE else Condition.STATE_FALSE, Condition.SOURCE_USER_ACTION))
    }
}
