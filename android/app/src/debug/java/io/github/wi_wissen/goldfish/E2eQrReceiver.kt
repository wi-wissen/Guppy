package io.github.wi_wissen.goldfish

import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import io.github.wi_wissen.goldfish.admin.PolicyComplianceActivity

/**
 * Opens the page of the QR setup as Android's assistant does, for android/e2e/qr.sh: "am" cannot send the bundle
 * of the QR code. Debug build only.
 */
class E2eQrReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val extras = PersistableBundle().apply {
            intent.getStringExtra("sealed")?.let { putString("guppy", it) } // without: the code of the station
            // Knox Mobile Enrollment adds fields of its own to the same bundle (docs/KNOX.md). They must not disturb.
            if (intent.getBooleanExtra("knox", false)) {
                mapOf("kmeUri" to "", "username" to "example", "password" to "example", "enrollment_id" to "1").forEach(::putString)
            }
        }
        context.startActivity(
            Intent(context, PolicyComplianceActivity::class.java)
                .putExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, extras)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        setResult(1, "ok", null)
    }
}
