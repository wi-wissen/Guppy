package io.github.wi_wissen.goldfish.apps

import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.config.StandardApp

/**
 * The start screen of a tablet that nobody has arranged, as a new Pixel has one: a few basic apps, always the same.
 * Everything else is in "Alle Apps". "Meine Dateien", "Klassenraum" and "Einstellungen" stand there by themselves.
 */
object StartPreset {
    private val dock = listOf(StandardApp.BROWSER, StandardApp.CAMERA, StandardApp.GALLERY)
    private val page = listOf(StandardApp.CLOCK, StandardApp.CALENDAR, StandardApp.CALCULATOR, StandardApp.NOTES)

    /** What Android brings itself, where a school does without the camera of the standard list. */
    private val cameras = listOf("com.google.android.GoogleCamera", "com.android.camera2")

    /**
     * [apps]: what the tablet has, the school's list in front. The first of the [browsers] among them is the one that opens
     * links. What is not there leaves no gap. The website shows the same: shared/home-fixtures/preset.json.
     */
    fun layout(apps: List<String>, browsers: Collection<String>): HomeLayout {
        fun place(app: StandardApp): String? {
            if (app == StandardApp.BROWSER) return apps.firstOrNull { it in browsers }
            val facts = StandardApps.of(app)
            return (listOf(facts.packageName) + facts.twins + if (app == StandardApp.CAMERA) cameras else emptyList()).firstOrNull { it in apps }
        }
        return HomeLayout(dock.mapNotNull(::place), listOf(page.mapNotNull(::place).map(HomeEntry::Item)).filter { it.isNotEmpty() })
    }
}
