package io.github.wi_wissen.goldfish.admin

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Bundle
import android.os.PersistableBundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.config.QrSetup
import io.github.wi_wissen.goldfish.graph
import io.github.wi_wissen.goldfish.setup.FinishOutcome
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.QrSetupScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** QR setup, step 1: Android asks for the kind of management. Always a fully managed device. */
class ProvisioningModeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val allowed = intent.getIntegerArrayListExtra(DevicePolicyManager.EXTRA_PROVISIONING_ALLOWED_PROVISIONING_MODES)
        val mode = DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE
        if (allowed != null && mode !in allowed) {
            setResult(RESULT_CANCELED)
        } else {
            setResult(RESULT_OK, Intent().putExtra(DevicePolicyManager.EXTRA_PROVISIONING_MODE, mode))
        }
        finish()
    }
}

/**
 * QR setup, step 2: Android lets the app apply its rules. The configuration came sealed inside the QR code; the
 * admin types the setup code and the number. It can also be left for the installer over USB.
 */
class PolicyComplianceActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val sealed = IntentCompat.getParcelableExtra(intent, DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, PersistableBundle::class.java)
            ?.getString("guppy")
        if (sealed == null || graph.state.finished) {
            leave()
            return
        }
        setContent {
            var busy by remember { mutableStateOf(false) }
            var problem by remember { mutableStateOf<String?>(null) }
            GuppyTheme {
                QrSetupScreen(busy, problem, ::leave) { code, number ->
                    busy = true
                    lifecycleScope.launch {
                        problem = withContext(Dispatchers.Default) { setUp(sealed, code, number) }
                        busy = false
                        if (problem == null) leave()
                    }
                }
            }
        }
    }

    /** Null: done. */
    private fun setUp(sealed: String, code: String, number: String): String? = when (val opened = QrSetup.open(sealed, code)) {
        QrSetup.Result.WrongCode -> getString(R.string.qr_wrong)
        QrSetup.Result.Unreadable -> getString(R.string.qr_unreadable)
        is QrSetup.Result.Opened -> when (val outcome = graph.finisher.finish(opened.setup, number)) {
            is FinishOutcome.Refused -> outcome.problems.first().let {
                val text = if (resources.configuration.locales[0].language == "de") it.de else it.en
                if (it.file.isEmpty()) text else "${it.file}: $text"
            }
            else -> {
                graph.afterQrSetup()
                null
            }
        }
    }

    /** Anything but OK would make Android erase the tablet again. */
    private fun leave() {
        setResult(RESULT_OK)
        finish()
    }
}
