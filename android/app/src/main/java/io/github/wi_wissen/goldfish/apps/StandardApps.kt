package io.github.wi_wissen.goldfish.apps

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.CAMERA
import android.Manifest.permission.MANAGE_EXTERNAL_STORAGE
import android.Manifest.permission.MANAGE_MEDIA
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
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import io.github.wi_wissen.goldfish.admin.AppSettings
import io.github.wi_wissen.goldfish.classroom.Blocks
import io.github.wi_wissen.goldfish.config.AndroidApp
import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.config.AppSource
import io.github.wi_wissen.goldfish.config.StandardApp

/** What an app opens for others: an [action], and with it files of this [type]. */
data class Opens(val action: String, val type: String? = null)

/**
 * One app of the standard list. The apps of Fossify were tried on Android 11 and 16: they work without the
 * internet and an account, and what is granted here holds over a reset.
 */
class StandardAppFacts(
    val packageName: String,
    /** SHA-256 of the certificate, from the index of F-Droid or the file itself. */
    val signer: String,
    /** Granted (true) or refused beforehand, so that it does not ask. */
    val rights: Map<String, Boolean> = emptyMap(),
    /** Rights that Android does not count among the ordinary ones. Only for the app of this very signer. */
    val ownRights: Set<String> = emptySet(),
    /** What it opens without the question "open with". */
    val opens: List<Opens> = emptyList(),
    /** Apps of Android and Google for the same. They stand beside it, and in its place on the start screen where it is missing. */
    val twins: Set<String> = emptySet(),
    val source: AppSource = AppSource.FDroid,
    val settings: Map<String, Any> = emptyMap(),
    /** Hundreds of megabytes: it comes after all others, and nothing waits for it. */
    val large: Boolean = false,
) {
    val entry: AndroidApp get() = AndroidApp(packageName, source, signer, settings)
}

/**
 * What every tablet of a school gets, unless android.json says something else: "add", "remove" and "extra" change this
 * list, "apps" replaces it. The whole school, with or without android.json, sees the same apps.
 */
object StandardApps {
    private const val FOSSIFY = "affdb124d3f4720c2f98dbca9eacba0514fba4306e20a2786c861c3c0d6ff292"

    /** Does not play a note without the right to notify: it shows a page about it instead. */
    const val MUSIC_PLAYER = "org.fossify.musicplayer"

    /** Shows the videos of YouTube, past the lists of the web filter. */
    const val LIBRETUBE = "com.github.libretube"

    /** Up to Android 12 the rights for the storage, then those for media. An app gets of them what it asks for. */
    private val PICTURES = listOf(
        READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED, READ_EXTERNAL_STORAGE, WRITE_EXTERNAL_STORAGE, ACCESS_MEDIA_LOCATION,
    )

    /**
     * Without it Fossify's gallery asks for the access to all files, after every reset again. The right for pictures alone
     * is enough for it, but Android 11 does not have that one yet.
     */
    private val ALBUMS = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MANAGE_MEDIA else MANAGE_EXTERNAL_STORAGE

    private fun allow(rights: List<String>) = rights.associateWith { true }
    private fun refuse(vararg rights: String) = rights.associateWith { false }
    private fun view(vararg types: String) = types.map { Opens(Intent.ACTION_VIEW, it) }

    /** Brave has a file for each kind of processor. */
    private val BRAVE = "https://github.com/brave/brave-browser/releases/latest/download/" + when (Build.SUPPORTED_ABIS.firstOrNull()) {
        "armeabi-v7a" -> "BraveMonoarm.apk"
        "x86_64" -> "BraveMonox64.apk" // emulators
        else -> "Bravearm64Universal.apk"
    }

    /** Only for ARM. Emulators translate the one for 64 bits. */
    private val ARM = (if (Build.SUPPORTED_ABIS.firstOrNull() == "armeabi-v7a") "legacy-armeabi-v7a" else "arm64") + ".apk"
    private const val BEARCRAFT = "75c802d4487299b7a5ff236077b90aed19124ca49fe046b381d467af038ceff2"

    /** No private tabs, no AI, no wallet, no news. The same as in shared/config-fixtures/valid/android-brave.json. */
    private val BRAVE_SETTINGS = mapOf(
        "TosDialogBehavior" to 2,
        "IncognitoModeAvailability" to 1,
        "BrowserSignin" to 0,
        "BraveAIChatEnabled" to false,
        "BraveWalletDisabled" to true,
        "BraveRewardsDisabled" to true,
        "BraveNewsDisabled" to true,
        "BraveTalkDisabled" to true,
        "BraveVPNDisabled" to true,
        "BraveP3AEnabled" to false,
        "BraveStatsPingEnabled" to false,
        "BraveWebDiscoveryEnabled" to false,
        "MetricsReportingEnabled" to false,
        "URLBlocklist" to listOf("chrome://flags"),
        "DeveloperToolsAvailability" to 2,
        "DnsOverHttpsMode" to "off",
    )

    private val facts = mapOf(
        StandardApp.BROWSER to StandardAppFacts(
            AppSettings.BRAVE, "9c2db70513515fdbfbbc585b3edf3d7123d4dc67c94ffd306361c1d79bbf18ac", source = AppSource.Https(BRAVE), settings = BRAVE_SETTINGS,
        ),
        StandardApp.LOCALSEND to StandardAppFacts(Blocks.LOCALSEND, "3220c353a73cfbd0c2f3052471c445324cf452bcba26de1c473a52fe5c44e1d6"),
        StandardApp.GALLERY to StandardAppFacts(
            "org.fossify.gallery", FOSSIFY, allow(PICTURES), setOf(ALBUMS), view("image/*", "video/*"),
            setOf("com.google.android.apps.photos", "com.android.gallery3d"),
        ),
        StandardApp.DOCUMENTS to StandardAppFacts("org.fossify.documents", FOSSIFY, opens = view("application/pdf")),
        StandardApp.MUSIC to StandardAppFacts(
            MUSIC_PLAYER, FOSSIFY, allow(listOf(READ_MEDIA_AUDIO, READ_EXTERNAL_STORAGE, WRITE_EXTERNAL_STORAGE)), opens = view("audio/*"),
            twins = setOf("com.google.android.apps.youtube.music", "com.android.music"),
        ),
        // It loads from YouTube itself, without a server between, and asks for no right. It looks for updates only by hand.
        StandardApp.YOUTUBE to StandardAppFacts(
            LIBRETUBE, "a86631e8cc555838e8dfc29019fb0f7dac333ef1cda1139c424d1a08d68a030b", twins = setOf("com.google.android.youtube"),
        ),
        // The camera of the maker stays beside it: it often can do more, for example read texts.
        StandardApp.CAMERA to StandardAppFacts(
            "org.fossify.camera", FOSSIFY, allow(PICTURES + CAMERA + RECORD_AUDIO) + refuse(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION),
            opens = listOf(MediaStore.ACTION_IMAGE_CAPTURE, MediaStore.ACTION_VIDEO_CAPTURE, MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).map(::Opens),
        ),
        StandardApp.CLOCK to StandardAppFacts(
            "org.fossify.clock", FOSSIFY,
            opens = listOf(AlarmClock.ACTION_SET_ALARM, AlarmClock.ACTION_SET_TIMER, AlarmClock.ACTION_SHOW_ALARMS).map(::Opens),
            twins = setOf("com.google.android.deskclock", "com.android.deskclock"),
        ),
        StandardApp.CALENDAR to StandardAppFacts(
            "org.fossify.calendar", FOSSIFY, allow(listOf(READ_CALENDAR, WRITE_CALENDAR)) + refuse(READ_CONTACTS),
            twins = setOf("com.google.android.calendar", "com.android.calendar"),
        ),
        StandardApp.CALCULATOR to StandardAppFacts(
            "org.fossify.math", FOSSIFY, twins = setOf("com.google.android.calculator", "com.android.calculator2"),
        ),
        StandardApp.NOTES to StandardAppFacts("org.fossify.notes", FOSSIFY, twins = setOf("com.google.android.keep")),
        StandardApp.ANIMATION to StandardAppFacts(
            "io.github.artcraftandroid.tooncraft", BEARCRAFT, allow(listOf(RECORD_AUDIO)),
            source = AppSource.GitHubRelease("bearcraft-studios/tooncraft", "tooncraft-{version}-android-$ARM"),
        ),
        StandardApp.PAINTING to StandardAppFacts(
            "io.github.artcraftandroid.procraft", BEARCRAFT, source = AppSource.GitHubRelease("bearcraft-studios/procraft", "procraft-{version}-android-$ARM"), large = true, // 330 MB
        ),
        // Only for 64 bits.
        StandardApp.VIDEO_STUDIO to StandardAppFacts(
            "io.github.artcraftandroid.capcraft", "7356d58ae3446b3e6cc457d0b9901700376c787310c9dba14e9c11866588eeb5",
            allow(PICTURES + READ_MEDIA_AUDIO + RECORD_AUDIO),
            source = AppSource.GitHubRelease("bearcraft-studios/capcraft-android", "capcraft-android-{version}.apk"),
        ),
        // Only on request. The file with the sounds inside, 800 MB. The small one asks to load them, after every reset again.
        // It cannot replace itself with the small one: nobody but Guppy installs apps on the tablet.
        StandardApp.MUSIC_STUDIO to StandardAppFacts(
            "dev.daijro.honeydew", "984dcba46c91497e007b46877d6eb266aea582dedfefb4d8fe53105648cb97c6", allow(listOf(RECORD_AUDIO)),
            source = AppSource.GitHubRelease("daijro/honeydew", "honeydew-android-{version}-arm.apk"), large = true,
        ),
    )

    val all: Collection<StandardAppFacts> = facts.values
    fun of(app: StandardApp): StandardAppFacts = facts.getValue(app)
    val packages: Set<String> = all.mapTo(LinkedHashSet()) { it.packageName }
    val large: Set<String> = all.filter { it.large }.mapTo(HashSet()) { it.packageName }

    /** Those that belong on the tablet. Also if the school lists one of them itself: it works the same way. */
    fun chosen(android: AndroidConfig): List<StandardAppFacts> = android.apps.mapTo(HashSet()) { it.packageName }.let { names -> all.filter { it.packageName in names } }

    /**
     * Every app of the tablet in "apps", whatever the file says. What the school adds stands in front, so a browser of its
     * own is the one that opens links, and its entry replaces that of the standard list for the same app.
     */
    fun resolve(android: AndroidConfig): AndroidConfig {
        if (android.wholeList) return android
        val added = android.add.mapTo(HashSet()) { it.packageName }
        val standard = StandardApp.entries.filter { if (it.onRequest) it in android.extra else it !in android.remove }.map { facts.getValue(it).entry }.filter { it.packageName !in added }
        return android.copy(apps = android.add + standard, wholeList = true, add = emptyList(), remove = emptySet(), extra = emptySet())
    }
}
