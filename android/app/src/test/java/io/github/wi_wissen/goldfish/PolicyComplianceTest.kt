package io.github.wi_wissen.goldfish

import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.PersistableBundle
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.admin.PolicyComplianceActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, qualifiers = "de-w1280dp-h800dp-land-mdpi")
class PolicyComplianceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun `what was typed stays when Android builds the page anew`() {
        val extras = PersistableBundle().apply { putString("guppy", "1.not.a.configuration") }
        val setup = Intent(ApplicationProvider.getApplicationContext(), PolicyComplianceActivity::class.java)
            .putExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, extras)
        ActivityScenario.launch<PolicyComplianceActivity>(setup).use { page ->
            compose.onNodeWithText("Einrichtungscode").performTextInput("ABCDE-12345")
            page.recreate()
            compose.onNodeWithText("Nummer").performTextInput("07")
            page.recreate()
            compose.onNodeWithText("ABCDE-12345").assertIsDisplayed()
            compose.onNodeWithText("07").assertIsDisplayed()
        }
    }
}
