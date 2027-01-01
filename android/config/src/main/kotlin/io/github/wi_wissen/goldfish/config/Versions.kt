package io.github.wi_wissen.goldfish.config

import java.time.LocalDate
import java.time.format.DateTimeParseException

/** How far an update is. */
public enum class UpdateProgress(public val id: String) {
    CURRENT("current"),

    /** Only of Guppy itself: Android tells nobody how far it is. */
    LOADING("loading"),
    WAITING("waiting"),

    /** Only of Android: it was asked to install what is waiting, and restarts by itself when that is done. */
    INSTALLING("installing"),
    ;

    internal companion object {
        fun of(id: Any?): UpdateProgress? = entries.firstOrNull { it.id == id }
    }
}

/**
 * The versions of a tablet, as the school server and the classroom get them: short texts, each of them optional. The names
 * are the same in both (docs/ANDROID-UPDATES.md). A device with Goldfish OS sends none of them.
 */
public data class Versions(
    /** Of this app, for example "Guppy 0.1.0". */
    val app: String = "",
    val appProgress: UpdateProgress? = null,
    /** For example "14". */
    val android: String = "",
    /** The security patch of this tablet. */
    val patch: LocalDate? = null,
    val androidProgress: UpdateProgress? = null,
    val waitingSince: LocalDate? = null,
    /** When Google's security updates for this version of Android end or have ended. Null: nobody has said so. */
    val supportEnd: LocalDate? = null,
) {
    public val isEmpty: Boolean get() = this == NONE

    /** Something can be installed now. */
    public val isWaiting: Boolean get() = appProgress == UpdateProgress.WAITING || androidProgress == UpdateProgress.WAITING

    /** Google makes no more security updates for this version of Android. */
    public fun isUnsupported(today: LocalDate): Boolean = supportEnd != null && supportEnd < today

    /** Long without a security update, whoever is to blame. */
    public fun isPatchOld(today: LocalDate): Boolean = patch != null && patch < today.minusMonths(OLD_MONTHS)

    public fun toMap(): Map<String, String> = linkedMapOf(
        "image_version" to app, "image_state" to appProgress?.id.orEmpty(), "android_version" to android, "android_patch" to text(patch),
        "android_state" to androidProgress?.id.orEmpty(), "android_waiting_since" to text(waitingSince), "android_support_end" to text(supportEnd),
    ).filterValues { it.isNotEmpty() }

    private fun text(date: LocalDate?) = date?.toString().orEmpty()

    public companion object {
        public val NONE: Versions = Versions()
        public const val OLD_MONTHS: Long = 6

        /** From another device, so nothing in it is believed. */
        public fun read(value: Any?): Versions {
            val map = value as? Map<*, *> ?: return NONE
            fun text(key: String) = (map[key] as? String).orEmpty().filter { it.code in 32..126 }.trim().take(MAX_TEXT)
            return Versions(
                text("image_version"), UpdateProgress.of(map["image_state"]), text("android_version"), date(map["android_patch"]),
                UpdateProgress.of(map["android_state"]), date(map["android_waiting_since"]), date(map["android_support_end"]),
            )
        }

        /** Null: no date of the form 2026-02-02. */
        public fun date(value: Any?): LocalDate? = try {
            (value as? String)?.takeIf { it.length == 10 }?.let(LocalDate::parse)
        } catch (_: DateTimeParseException) {
            null
        }

        private const val MAX_TEXT = 40
    }
}
