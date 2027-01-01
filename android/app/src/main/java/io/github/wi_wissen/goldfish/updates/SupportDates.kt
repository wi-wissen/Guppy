package io.github.wi_wissen.goldfish.updates

import java.time.LocalDate

/**
 * Until when Google made security updates for a version of Android, by https://endoflife.date/android (MIT licence), as of
 * 2027-01-01. To renew it, copy "eol" of the versions that have a date from there, with the API version as the key.
 */
object SupportDates {
    private val ENDS = mapOf(30 to "2024-02-05", 31 to "2025-03-03", 32 to "2025-03-03", 33 to "2026-02-02")

    /** Null: it has not ended, or nobody knows the version. */
    fun endOf(sdk: Int): LocalDate? = ENDS[sdk]?.let(LocalDate::parse)
}
