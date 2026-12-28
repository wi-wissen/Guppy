package io.github.wi_wissen.goldfish

import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.PersistableBundle
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.admin.PolicyComplianceActivity
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, qualifiers = "de-w1280dp-h800dp-land-mdpi")
class PolicyComplianceTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun launch(settings: String): ActivityScenario<PolicyComplianceActivity> {
        val extras = PersistableBundle().apply { putString("guppy", settings) }
        return ActivityScenario.launch(
            Intent(ApplicationProvider.getApplicationContext(), PolicyComplianceActivity::class.java)
                .putExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, extras),
        )
    }

    @Test
    fun `what was typed stays when Android builds the page anew`() {
        launch("1.not.a.configuration").use { page ->
            compose.onNodeWithText("Einrichtungscode").performTextInput("ABCDE-12345")
            page.recreate()
            compose.onNodeWithText("ABCDE-12345").assertIsDisplayed()
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `the code for the whole school asks for room and number, and keeps them`() {
        val codes = JSONObject(File("../../shared/qr-fixtures/codes.json").readText()).getJSONArray("codes")
        val school = (0 until codes.length()).map(codes::getJSONObject).first { it.isNull("code") && !it.getJSONObject("content").has("room") }
        launch(school.getString("text")).use { page ->
            compose.waitUntilExactlyOneExists(hasText("Raum"), 20_000)
            compose.onNodeWithText("Raum").performTextInput("r204")
            page.recreate()
            compose.onNodeWithText("Nummer").performTextInput("07")
            page.recreate()
            compose.onNodeWithText("r204").assertIsDisplayed()
            compose.onNodeWithText("07").assertIsDisplayed()
        }
    }
}
