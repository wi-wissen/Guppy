package io.github.wi_wissen.goldfish.admin

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Apps somebody has chosen for good for a kind of link or file, with "Always" in Android's question. Such a choice
 * outlives the reset, and Android gives a device owner no way to clear it. So the admin is told, and can clear it in
 * the settings of that app.
 */
class AppChoices(
    /** The activities that are chosen for good. Android brings some of its own. */
    private val chosen: () -> Set<String>,
    /** Those that were there after the setup, null before. */
    private val getFirst: () -> Set<String>?,
    private val setFirst: (Set<String>) -> Unit,
) {
    /** Once, before anybody has used the tablet. */
    @Synchronized
    fun remember() {
        if (getFirst() == null) setFirst(chosen())
    }

    /** The packages that were chosen since then. */
    fun since(): List<String> {
        val first = getFirst() ?: return emptyList()
        return (chosen() - first).map { it.substringBefore('/') }.distinct().sorted()
    }

    companion object {
        /** Asked for one app Android names only what was chosen with "Always", asked for all also the last "Just once". */
        @Suppress("DEPRECATION") // still answers for the choices of a person
        fun stored(context: Context): Set<String> {
            val packages = context.packageManager
            return preferred(packages, null).map { it.packageName }.toSet().minus(context.packageName)
                .flatMap { preferred(packages, it) }.map { it.flattenToString() }.toSet()
        }

        @Suppress("DEPRECATION")
        private fun preferred(packages: PackageManager, app: String?): List<ComponentName> =
            mutableListOf<ComponentName>().also { packages.getPreferredActivities(mutableListOf(), it, app) }
    }
}
