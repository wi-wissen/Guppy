package io.github.wi_wissen.goldfish

import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import io.github.wi_wissen.goldfish.admin.AdminReceiver
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Base64

/** For android/e2e/apps.py: the search for updates and its results, as "Geräte-Einrichtung" shows them. */
class E2eAppsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val updater = context.graph.updater
        when (intent.getStringExtra("do")) {
            // The certificate of the test server. Only this build accepts it, see res/xml/e2e_network.xml.
            "trust" -> {
                val policy = context.getSystemService(DevicePolicyManager::class.java)
                val certificate = Base64.getDecoder().decode(intent.getStringExtra("certificate"))
                val done = policy.installCaCert(ComponentName(context, AdminReceiver::class.java), certificate)
                return setResult(1, if (done) "ok" else "refused", null)
            }
            "check" -> context.graph.scope.launch { updater.run() }
            "restrict" -> {
                val json = JSONObject(String(Base64.getDecoder().decode(intent.getStringExtra("values"))))
                val values = json.keys().asSequence().associateWith { key ->
                    json.get(key).let { v -> if (v is org.json.JSONArray) (0 until v.length()).map(v::getString) else v }
                }
                context.graph.control.setAppPolicy(intent.getStringExtra("package")!!, values)
                return setResult(1, "ok " + values.size, null)
            }
        }
        val state = updater.status.value
        val results = JSONObject(state.results.mapValues { it.value.name })
        setResult(1, JSONObject().put("running", state.running).put("results", results).toString(), null)
    }
}
