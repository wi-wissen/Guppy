package io.github.wi_wissen.goldfish.devicetest

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserManager
import android.webkit.WebView
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.admin.FactoryResetProtection
import io.github.wi_wissen.goldfish.admin.OwnRight
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.classroom.NetworkCheck
import io.github.wi_wissen.goldfish.notices.NoticeListener
import io.github.wi_wissen.goldfish.reset.ResetStepId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** The list "Gerätetest vor Etappe 1" of the specification. */
enum class TestItem(val manual: Boolean) {
    DEVICE_OWNER(false),
    CAPTURE(false),
    FILES(false),
    DRIVES(false),
    ACCESSIBILITY(false),
    NOTICES(false),
    SETTINGS(false),
    NETWORK(false),
    CLEAR_APPS(false),
    WEB_VIEW(false),
    FACTORY_RESET(true),
    LOCK_PAGE(true),
    DESKTOP(true),
}

enum class TestVerdict { OPEN, OK, FAILED }

/** [detail] is a short technical note such as package names, shown as it is. */
data class TestResult(val verdict: TestVerdict, val detail: String = "")

/** Runs what the app can check itself and remembers what the admin saw. */
class DeviceTest(private val context: Context, private val graph: AppGraph) {
    /** As remembered, but a service that was switched off since then does not count as running. */
    fun results(): Map<TestItem, TestResult> = parse(graph.state.deviceTest).let { found ->
        val running = mapOf(TestItem.ACCESSIBILITY to isHelping, TestItem.NOTICES to isListening)
        found.mapValues { (item, result) -> if (result.verdict == TestVerdict.OK && running[item] == false) TestResult(TestVerdict.FAILED) else result }
    }

    private val isHelping get() = GuppyAccessibilityService.instance.value != null
    private val isListening get() = NoticeListener.instance.value != null

    fun note(item: TestItem, ok: Boolean) =
        store(results() + (item to TestResult(if (ok) TestVerdict.OK else TestVerdict.FAILED, hint(item))))

    /** Takes some seconds; the screen flickers for a moment while the recording is tried. */
    suspend fun run(): Map<TestItem, TestResult> {
        graph.policies.grantOwnRights()
        val found = results().toMutableMap()
        found[TestItem.DEVICE_OWNER] = verdict(graph.control.isDeviceOwner)
        // Android connects the service itself after a restart; being switched on is not enough.
        found[TestItem.ACCESSIBILITY] = verdict(isHelping)
        found[TestItem.NOTICES] = verdict(isListening)
        found[TestItem.CAPTURE] = verdict(graph.capture.probe())
        found[TestItem.FILES] = verdict(graph.control.holds(OwnRight.FILES))
        // Both ways work, so this says which one the tablet has, and whether a kiosk without files can stop it.
        val stops = graph.fileGuard.works(graph.kiosk.screen.value)
        found[TestItem.DRIVES] = TestResult(
            if (stops) TestVerdict.OK else TestVerdict.FAILED,
            (graph.fileApp.packageName?.let { "${graph.fileApp.label} ($it)" } ?: "Guppy") + if (stops) "" else ", kiosk: not stopped",
        )
        found[TestItem.NETWORK] = withContext(Dispatchers.IO) { NetworkCheck.run() }
            .let { TestResult(if (it == null) TestVerdict.OK else TestVerdict.FAILED, it.orEmpty()) }
        found[TestItem.SETTINGS] = graph.settingsGaps()
            .let { TestResult(if (it.isEmpty()) TestVerdict.OK else TestVerdict.FAILED, it.joinToString()) }
        found[TestItem.CLEAR_APPS] = graph.state.resetReport?.steps?.find { it.step == ResetStepId.APPS }
            ?.let { TestResult(if (it.ok) TestVerdict.OK else TestVerdict.FAILED, it.failures.joinToString()) }
            ?: TestResult(TestVerdict.OPEN)
        found[TestItem.WEB_VIEW] = webView(runCatching { WebView.getCurrentWebViewPackage()?.versionName }.getOrNull())
        TestItem.entries.filter { it.manual }.forEach { item ->
            found[item] = (found[item] ?: TestResult(TestVerdict.OPEN)).copy(detail = hint(item))
        }
        if (!graph.policies.isActive(UserManager.DISALLOW_FACTORY_RESET)) {
            found[TestItem.FACTORY_RESET] = TestResult(TestVerdict.FAILED, "DISALLOW_FACTORY_RESET")
        }
        store(found)
        return found
    }

    private fun hint(item: TestItem): String = when (item) {
        TestItem.FACTORY_RESET -> when (graph.policies.factoryResetProtection) {
            FactoryResetProtection.ACTIVE -> "FRP: active"
            FactoryResetProtection.NO_ACCOUNTS -> "FRP: factory_reset_accounts = []"
            FactoryResetProtection.UNSUPPORTED -> "FRP: unsupported"
            null -> ""
        }
        TestItem.DESKTOP -> {
            val windows = context.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)
            "Android ${Build.VERSION.RELEASE}, freeform: ${if (windows) "yes" else "no"}"
        }
        else -> ""
    }

    private fun verdict(ok: Boolean) = TestResult(if (ok) TestVerdict.OK else TestVerdict.FAILED)

    private fun store(results: Map<TestItem, TestResult>) {
        val root = JSONObject()
        results.forEach { (item, result) ->
            root.put(item.name, JSONObject().put("verdict", result.verdict.name).put("detail", result.detail))
        }
        graph.state.deviceTest = root.toString()
    }

    companion object {
        /**
         * Android System WebView is updated by the app store, and without a Google account perhaps by nobody. Guppy keeps
         * its own rules with any version, but websites and their security need a recent one.
         */
        private const val MIN_WEB_VIEW = 120

        fun webView(version: String?): TestResult {
            val good = (version?.substringBefore('.')?.toIntOrNull() ?: 0) >= MIN_WEB_VIEW
            return TestResult(if (good) TestVerdict.OK else TestVerdict.FAILED, "WebView ${version ?: "-"}")
        }

        fun parse(text: String?): Map<TestItem, TestResult> = try {
            val root = JSONObject(text ?: "{}")
            TestItem.entries.associateWith { item ->
                val entry = root.optJSONObject(item.name)
                TestResult(
                    TestVerdict.entries.find { it.name == entry?.optString("verdict") } ?: TestVerdict.OPEN,
                    entry?.optString("detail").orEmpty(),
                )
            }
        } catch (_: JSONException) {
            TestItem.entries.associateWith { TestResult(TestVerdict.OPEN) }
        }
    }
}
