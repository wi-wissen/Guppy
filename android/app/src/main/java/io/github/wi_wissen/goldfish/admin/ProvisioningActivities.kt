package io.github.wi_wissen.goldfish.admin

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PersistableBundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.graph
import io.github.wi_wissen.goldfish.setup.qr.QrActions
import io.github.wi_wissen.goldfish.setup.qr.QrInput
import io.github.wi_wissen.goldfish.setup.qr.QrSetupFlow
import io.github.wi_wissen.goldfish.setup.qr.QrSetupScreen
import io.github.wi_wissen.goldfish.setup.qr.QrState
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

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
 * QR setup, step 2, before Android's assistant ends. The QR code of the website brings a sealed configuration:
 * code and number are asked for here. Without one there is nothing to do yet, the configuration comes over USB.
 */
class PolicyComplianceActivity : ComponentActivity() {
    /** Android may build the page anew at any time, for example when its colours change right after the first start. */
    internal class Model : ViewModel() {
        var flow: QrSetupFlow? = null
        val input = QrInput()
    }

    private val model by viewModels<Model>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sealed = IntentCompat.getParcelableExtra(
            intent, DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, PersistableBundle::class.java,
        )?.getString(CONFIGURATION)
        if (sealed == null || graph.state.finished) return end()
        enableEdgeToEdge()
        // Leaving without an answer would make Android give up the setup and reset the tablet.
        onBackPressedDispatcher.addCallback(this) { }
        val flow = model.flow ?: graph.qrSetup(sealed).also { model.flow = it }
        val actions = QrActions(
            enter = { code, number -> model.viewModelScope.launch { flow.enter(code, number) } },
            confirm = { model.viewModelScope.launch { flow.confirm() } },
            change = { model.viewModelScope.launch { flow.change() } },
            openFilesPage = ::openFilesPage,
            openHelpPage = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            skipHelp = { model.viewModelScope.launch { flow.skipHelp() } },
            useUsb = { model.viewModelScope.launch { flow.useUsbInstead() } },
        )
        lifecycleScope.launch {
            flow.state.first { it == QrState.Done }
            end()
        }
        lifecycleScope.launch {
            GuppyAccessibilityService.instance.filterNotNull().collect {
                if (flow.state.value !is QrState.Help) return@collect
                // Closes Android's page above this one. From here on [onResume] goes on, never below that page.
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) model.viewModelScope.launch { flow.returned() } else comeBack()
            }
        }
        setContent {
            val state by flow.state.collectAsStateWithLifecycle()
            GuppyTheme { QrSetupScreen(state, actions, model.input) }
        }
    }

    override fun onResume() {
        super.onResume()
        model.flow?.let { model.viewModelScope.launch { it.returned() } }
    }

    private fun comeBack() = startActivity(
        Intent(this, PolicyComplianceActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    )

    private fun end() {
        setResult(RESULT_OK)
        finish()
    }

    private fun openFilesPage() {
        val own = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", packageName, null))
        try {
            startActivity(own)
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) // the list of all apps
        }
    }

    private companion object {
        /** The key in the extras, see docs/SETUP-PROTOCOL.md. */
        const val CONFIGURATION = "guppy"
    }
}
