package io.github.wi_wissen.goldfish.apps

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.CAMERA
import android.Manifest.permission.READ_CALENDAR
import android.Manifest.permission.READ_CONTACTS
import android.Manifest.permission.READ_EXTERNAL_STORAGE
import android.Manifest.permission.READ_MEDIA_AUDIO
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
import android.Manifest.permission.RECORD_AUDIO
import android.Manifest.permission.WRITE_CALENDAR
import android.Manifest.permission.WRITE_EXTERNAL_STORAGE
import android.content.Intent
import android.provider.AlarmClock
import android.provider.MediaStore
import io.github.wi_wissen.goldfish.config.AndroidApp
import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.config.AppSource
import io.github.wi_wissen.goldfish.config.BasicApp

/** What an app opens for others: an [action], and with it files of this [type]. */
data class Opens(val action: String, val type: String? = null)

/**
 * One of the free apps behind "basic_apps". All of them were tried on Android 11 and 16: they work without the internet
 * and an account, and what is granted here holds over a reset.
 */
class BasicAppFacts(
    val packageName: String,
    /** SHA-256 of the certificate, from the index of F-Droid. */
    val signer: String,
    /** Granted (true) or refused beforehand, so that it does not ask. */
    val rights: Map<String, Boolean> = emptyMap(),
    /** What it opens on a pupil tablet without the question "open with". */
    val opens: List<Opens> = emptyList(),
    /** Apps of Android and Google for the same, which would stand beside it. Other makers follow with a real tablet. */
    val twins: Set<String> = emptySet(),
)

object BasicApps {
    private const val FOSSIFY = "affdb124d3f4720c2f98dbca9eacba0514fba4306e20a2786c861c3c0d6ff292"
    private const val GRAMOPHONE = "f451197ad7b80bd1bc981ba38a2c49d471856fb38bcc333676d6e8f8f3ce5d6e"

    /** Up to Android 12 the rights for the storage, then those for media. An app gets of them what it asks for. */
    private val PICTURES = listOf(
        READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED, READ_EXTERNAL_STORAGE, WRITE_EXTERNAL_STORAGE, ACCESS_MEDIA_LOCATION,
    )

    private fun allow(rights: List<String>) = rights.associateWith { true }
    private fun refuse(vararg rights: String) = rights.associateWith { false }
    private fun view(vararg types: String) = types.map { Opens(Intent.ACTION_VIEW, it) }

    private val facts = mapOf(
        BasicApp.GALLERY to BasicAppFacts(
            "org.fossify.gallery", FOSSIFY, allow(PICTURES), view("image/*", "video/*"),
            setOf("com.google.android.apps.photos", "com.android.gallery3d"),
        ),
        BasicApp.DOCUMENTS to BasicAppFacts("org.fossify.documents", FOSSIFY, opens = view("application/pdf")),
        BasicApp.MUSIC to BasicAppFacts(
            "org.akanework.gramophone", GRAMOPHONE, allow(PICTURES + READ_MEDIA_AUDIO), view("audio/*"),
            setOf("com.google.android.apps.youtube.music", "com.android.music"),
        ),
        // The camera of the maker stays beside it: it often can do more, for example read texts.
        BasicApp.CAMERA to BasicAppFacts(
            "org.fossify.camera", FOSSIFY, allow(PICTURES + CAMERA + RECORD_AUDIO) + refuse(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION),
            listOf(MediaStore.ACTION_IMAGE_CAPTURE, MediaStore.ACTION_VIDEO_CAPTURE, MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).map(::Opens),
        ),
        BasicApp.CLOCK to BasicAppFacts(
            "org.fossify.clock", FOSSIFY,
            opens = listOf(AlarmClock.ACTION_SET_ALARM, AlarmClock.ACTION_SET_TIMER, AlarmClock.ACTION_SHOW_ALARMS).map(::Opens),
            twins = setOf("com.google.android.deskclock", "com.android.deskclock"),
        ),
        BasicApp.CALENDAR to BasicAppFacts(
            "org.fossify.calendar", FOSSIFY, allow(listOf(READ_CALENDAR, WRITE_CALENDAR)) + refuse(READ_CONTACTS),
            twins = setOf("com.google.android.calendar", "com.android.calendar"),
        ),
        BasicApp.CALCULATOR to BasicAppFacts(
            "org.fossify.math", FOSSIFY, twins = setOf("com.google.android.calculator", "com.android.calculator2"),
        ),
        BasicApp.NOTES to BasicAppFacts("org.fossify.notes", FOSSIFY, twins = setOf("com.google.android.keep")),
    )

    val all: Collection<BasicAppFacts> = facts.values
    val packages: Set<String> = all.mapTo(LinkedHashSet()) { it.packageName }

    /** What the school has chosen, in the order of the start screen's list. */
    fun chosen(android: AndroidConfig): List<BasicAppFacts> = BasicApp.entries.filter { it in android.basicApps }.map(facts::getValue)

    /** Every app that belongs on the tablet. What the school says about one of the basic apps itself wins. */
    fun wanted(android: AndroidConfig): List<AndroidApp> {
        val named = android.apps.mapTo(HashSet()) { it.packageName }
        return android.apps + chosen(android).filter { it.packageName !in named }.map { AndroidApp(it.packageName, AppSource.FDroid, it.signer) }
    }
}
