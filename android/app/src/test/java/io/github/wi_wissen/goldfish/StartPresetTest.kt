package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.apps.StartPreset
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** shared/home-fixtures/preset.json: the website shows the same start screen. */
@RunWith(RobolectricTestRunner::class)
class StartPresetTest {
    private fun JSONArray.texts() = List(length()) { getString(it) }

    @Test
    fun `a few basic apps and nothing else`() {
        val cases = JSONObject(File("../../shared/home-fixtures/preset.json").readText()).getJSONArray("cases")
        assertTrue(cases.length() > 4)
        for (at in 0 until cases.length()) {
            val case = cases.getJSONObject(at)
            val pages = case.getJSONObject("home").getJSONArray("pages")
            val home = HomeLayout(case.getJSONObject("home").getJSONArray("dock").texts(), List(pages.length()) { pages.getJSONArray(it).texts().map(HomeEntry::Item) })
            assertEquals(case.getString("name"), home, StartPreset.layout(case.getJSONArray("apps").texts(), case.getJSONArray("browsers").texts()))
        }
    }
}
