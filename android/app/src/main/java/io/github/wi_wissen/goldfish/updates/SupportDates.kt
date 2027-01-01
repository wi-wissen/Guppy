package io.github.wi_wissen.goldfish.updates

import android.util.Log
import io.github.wi_wissen.goldfish.apps.Downloads
import io.github.wi_wissen.goldfish.config.Versions
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.LocalDate

/**
 * Until when Google makes security updates for a version of Android, by endoflife.date (MIT). The app has the dates of the day it
 * was built, and takes newer ones from Guppy's website, never from endoflife.date itself.
 */
class SupportDates(private val builtIn: () -> String, private val stored: File, private val downloads: Downloads, private val base: String) {
    @Volatile
    private var known: Map<Int, LocalDate>? = null

    /** Null: it has not ended, or nobody knows the version. */
    fun endOf(sdk: Int): LocalDate? = (known ?: read().also { known = it })[sdk]

    private fun read(): Map<Int, LocalDate> = (try {
        stored.takeIf(File::exists)?.readText()?.let(::parse)
    } catch (_: IOException) {
        null
    }) ?: parse(builtIn()).orEmpty()

    /** Without an answer everything stays as it is. */
    suspend fun refresh() {
        if (base.isEmpty()) return
        val text = try {
            downloads.text("$base/android-support.json")
        } catch (e: IOException) {
            Log.i("Guppy", "no newer dates for the versions of Android: ${e.javaClass.simpleName}")
            return
        }
        val dates = parse(text) ?: return
        known = dates
        try {
            val next = File(stored.path + ".new")
            next.writeText(text)
            if (!next.renameTo(stored)) next.delete()
        } catch (_: IOException) {
            // The next time.
        }
    }

    companion object {
        /** Null: not such a file. */
        fun parse(text: String): Map<Int, LocalDate>? = try {
            val ends = JSONObject(text).getJSONObject("ends")
            ends.keys().asSequence().mapNotNull { key -> key.toIntOrNull()?.let { sdk -> Versions.date(ends.opt(key))?.let { sdk to it } } }.toMap()
        } catch (_: JSONException) {
            null
        }
    }
}
