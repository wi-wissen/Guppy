package io.github.wi_wissen.goldfish

import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import io.github.wi_wissen.goldfish.admin.AdminReceiver
import io.github.wi_wissen.goldfish.look.AppIcons
import io.github.wi_wissen.goldfish.look.iconOutline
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
            "a_day_later" -> context.graph.state.run { lastLook -= 24 * 3_600_000L } // as if the last look was a day longer ago
            "check" -> context.graph.scope.launch { updater.run() }
            "icons" -> {
                val maker = AppIcons(context)
                val wrong = JSONObject()
                context.graph.catalog.startApps(emptyList(), only = false).forEach { wrong.put(it.packageName, outsideTheShape(maker.of(it.packageName, it.icon).icon)) }
                return setResult(1, wrong.toString(), null)
            }
        }
        val state = updater.status.value
        val results = JSONObject(state.results.mapValues { it.value.name })
        val large = JSONObject(context.graph.largeUpdater.status.value.results.mapValues { it.value.name })
        setResult(1, JSONObject().put("running", state.running).put("results", results).put("large", large).toString(), null)
    }

    /** How many places of the icon differ from the common shape: clear inside it or filled outside. */
    private fun outsideTheShape(icon: Bitmap): Int {
        val shape = Bitmap.createBitmap(icon.width, icon.height, Bitmap.Config.ARGB_8888)
        Canvas(shape).drawPath(iconOutline(icon.width.toFloat()), Paint())
        fun Bitmap.filled() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }.map { it ushr 24 > 127 }
        return shape.filled().zip(icon.filled()).count { (wanted, there) -> wanted != there }
    }
}
