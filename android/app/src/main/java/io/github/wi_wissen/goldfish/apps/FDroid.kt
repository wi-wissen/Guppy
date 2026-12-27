package io.github.wi_wissen.goldfish.apps

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/**
 * Finds the current version of an app on f-droid.org.
 *
 * F-Droid builds some apps once per processor type, each with its own version code, and the short
 * answer for one app does not say which is which. So the end of each APK, its table of contents,
 * is read first. The signed index would name everything but has tens of megabytes for each check
 * of each tablet; the signature of the APK is checked before the installation either way.
 */
class FDroid(
    private val downloads: Downloads,
    private val abis: List<String>,
    private val base: String = "https://f-droid.org",
) {
    data class Found(val versionCode: Long, val url: String)

    /** Null if nothing newer than [installed] fits this tablet. */
    suspend fun find(packageName: String, installed: Long?): Found? {
        val versions = parse(downloads.text("$base/api/v1/packages/$packageName"))
        for (code in versions) {
            if (installed != null && code <= installed) return null
            val url = "$base/repo/${packageName}_$code.apk"
            val inside = try {
                ApkContents.abis(downloads, url)
            } catch (e: HttpStatusException) {
                if (e.status == 404) continue // listed, but not published yet
                throw e
            }
            // Unknown contents: load it, Android refuses what does not fit.
            if (inside == null || inside.isEmpty() || abis.any { it in inside }) return Found(code, url)
        }
        return null
    }

    companion object {
        /** The version codes that belong to the suggested version, the newest first. */
        fun parse(text: String): List<Long> = try {
            val root = JSONObject(text)
            val suggested = root.getLong("suggestedVersionCode")
            val list = root.getJSONArray("packages")
            val all = (0 until list.length()).map { list.getJSONObject(it) }
                .map { it.getLong("versionCode") to it.optString("versionName") }
            val name = all.firstOrNull { it.first == suggested }?.second
            val same = all.filter { it.second == name }.map { it.first }
            // The suggestion can be missing from the list: then take what is there and not newer.
            (same.ifEmpty { all.map { it.first }.filter { it <= suggested } }).sortedDescending().take(MAX_CANDIDATES)
        } catch (_: JSONException) {
            throw IOException("answer not understood")
        }

        private const val MAX_CANDIDATES = 8
    }
}
