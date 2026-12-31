// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

private const val HIDDEN = "<hidden>"

/** The configuration files a tablet takes, in the order they are checked. */
public enum class ConfigFile(
    public val fileName: String,
    /** The setup cannot finish without it. */
    public val required: Boolean = false,
    /** Holds a password or key: never log it, store it encrypted. */
    public val secret: Boolean = false,
) {
    DEVICE("device.json", required = true),
    ADMIN("admin.json", required = true, secret = true),
    NETWORK("network.json", secret = true),
    CLASSROOM("classroom.json", secret = true),
    NETDRIVES("netdrives.json"),
    DESKTOP("desktop.json"),
    SERVER("server.json", secret = true),
    ANDROID("android.json"),
    ;

    public companion object {
        /** The file of exactly this name, or null: such a file is refused. */
        public fun of(fileName: String): ConfigFile? = entries.firstOrNull { it.fileName == fileName }
    }
}

/** The checked content of one file. */
public sealed interface ConfigModel {
    public val file: ConfigFile
}

// --- device.json

public enum class DeviceRole { PUPIL, TEACHER }

/** [room] and [number] are trimmed and in lower case. */
public data class DeviceConfig(
    val room: String,
    val number: String,
    val role: DeviceRole = DeviceRole.PUPIL,
    /** "stable", "testing", a version of Goldfish OS, or null. */
    val updates: String? = null,
    /** "login": "screen", the device asks at every start who signs in. */
    val loginScreen: Boolean = false,
) : ConfigModel {
    override val file: ConfigFile get() = ConfigFile.DEVICE

    /** The device name, for example r204-07. */
    val name: String get() = "$room-$number"
}

// --- admin.json

public sealed interface AdminConfig : ConfigModel {
    override val file: ConfigFile get() = ConfigFile.ADMIN

    /**
     * As the maintainer writes it: the admin password for teaching and the main password for everything. At least one
     * of them; [GoldfishConfig.parsePackage] wants both. Hash them, store the hashes, forget the passwords.
     */
    public class Passwords(public val password: String?, public val mainPassword: String?) : AdminConfig {
        override fun toString(): String = "Passwords($HIDDEN)"
    }

    /** As a school server hands it out: crypt(3) hashes and GRUB's hash of the boot menu. */
    public class Hashes(public val passwordHash: String, public val mainHash: String?, public val bootHash: String? = null) : AdminConfig {
        override fun toString(): String = "Hashes($HIDDEN)"
    }
}

// --- network.json

/** [wifi] is null where the file configures no Wi-Fi. */
public data class NetworkConfig(val wifi: Wifi?) : ConfigModel {
    override val file: ConfigFile get() = ConfigFile.NETWORK
}

public class Wifi(
    public val ssid: String,
    /** null for an open network, and where [passwordStripped]. */
    public val password: String?,
    public val hidden: Boolean = false,
    /** The file has no password key at all, as a copy stored without its password. */
    public val passwordStripped: Boolean = false,
) {
    override fun toString(): String = "Wifi(ssid=$ssid, password=$HIDDEN, hidden=$hidden)"
}

// --- classroom.json

/**
 * What a device holds of the school's key. All it needs in daily use is [publicKey]. A setup brings [privateKey], a
 * school server [lockedKey]: the private key, encrypted with the admin password of the school.
 */
public class ClassroomConfig(
    public val publicKey: SchoolPublicKey,
    public val privateKey: SchoolKey? = null,
    public val lockedKey: LockedSchoolKey? = null,
) : ConfigModel {
    override val file: ConfigFile get() = ConfigFile.CLASSROOM

    /** `classroom.json` as a tablet stores it. It holds a secret if there is a [privateKey]. */
    public fun toBytes(): ByteArray {
        fun quoted(text: String) = "\"${text.replace("\n", "\\n")}\"" // base64 and the lines around it
        return listOfNotNull(
            "\"version\": 1",
            "\"school_public_key\": ${quoted(publicKey.line)}",
            lockedKey?.let { "\"locked_key\": ${quoted(it.pem)}" },
            privateKey?.let { "\"private_key\": ${quoted(it.privateKeyPem)}" },
        ).joinToString(", ", "{", "}").toByteArray()
    }

    override fun toString(): String = "ClassroomConfig(${publicKey.fingerprint()}, $HIDDEN)"
}

// --- netdrives.json

public data class NetdrivesConfig(val services: List<NetdriveService>) : ConfigModel {
    override val file: ConfigFile get() = ConfigFile.NETDRIVES
}

public data class NetdriveService(val name: String, val domain: String?, val drives: List<Netdrive>)

/** [url] is smb://, dav:// or davs:// with the server in lower case; it may contain {user}. */
public data class Netdrive(val name: String, val url: String, val personal: Boolean = false)

// --- desktop.json

public data class DesktopConfig(
    val bookmarks: List<Bookmark> = emptyList(),
    /** The file name of the picture next to desktop.json. */
    val wallpaper: String? = null,
    val pointer: Pointer? = null,
    val layout: DesktopLayout? = null,
    val appearance: Appearance? = null,
) : ConfigModel {
    override val file: ConfigFile get() = ConfigFile.DESKTOP
}

public data class Bookmark(val title: String, val url: String)

/** Speeds from -1.0 to 1.0. */
public data class Pointer(val touchpadSpeed: Double?, val mouseSpeed: Double?)

public enum class DesktopLayout { TASKBAR, DOCK }

/** [wallpaper] is the name of a picture of the selection in Goldfish OS, for example "beach". */
public data class Appearance(val style: Style?, val accent: Accent?, val wallpaper: String?)

public enum class Style { LIGHT, DARK }

public enum class Accent { BLUE, TEAL, GREEN, YELLOW, ORANGE, RED, PINK, PURPLE, SLATE }

// --- server.json

/** [server] is the device name of the school server in lower case, or null. */
public class ServerConfig(public val pairingKey: String, public val server: String?) : ConfigModel {
    override val file: ConfigFile get() = ConfigFile.SERVER

    override fun toString(): String = "ServerConfig(pairingKey=$HIDDEN, server=$server)"
}

// --- android.json

public data class AndroidConfig(
    /** "apps": the whole list. The app fills it with the standard list where the file has none, see [wholeList]. */
    val apps: List<AndroidApp> = emptyList(),
    val kiosk: Kiosk = Kiosk(),
    /** Google account IDs (digits), for FactoryResetProtectionPolicy. */
    val factoryResetAccounts: List<String> = emptyList(),
    /** Refine the bookmark with the same address ([WebAddress.key]), or add one that only tablets have. */
    val webApps: List<WebApp> = emptyList(),
    /** Null: Guppy arranges the start screen itself. */
    val home: HomeLayout? = null,
    /** App icons as drawings in the colour of the theme, as long as nobody chooses otherwise on the tablet. */
    val themedIcons: Boolean = false,
    /** What a teacher can limit the tablets to. */
    val appSets: List<AppSet> = emptyList(),
    /** The file has the key "apps", perhaps with an empty list. Without it the standard list of Guppy holds. */
    val wholeList: Boolean = false,
    /** On top of the standard list, or instead of its entry for the same app. */
    val add: List<AndroidApp> = emptyList(),
    /** Not wanted from the standard list. */
    val remove: Set<StandardApp> = emptySet(),
    /** Wanted on top: apps Guppy knows, but does not bring by itself ([StandardApp.onRequest]). */
    val extra: Set<StandardApp> = emptySet(),
) : ConfigModel {
    override val file: ConfigFile get() = ConfigFile.ANDROID
    /** Every app the school names, wherever it is. Among them can be addresses of bookmarks. */
    val named: Set<String>
        get() = (apps.map { it.packageName } + kiosk.packages + home?.items.orEmpty() + appSets.flatMap { it.items }).toSet()
}

/** The standard list, by what each app is for. Which app that is, is up to Guppy. */
public enum class StandardApp(
    public val id: String,
    /** Only where the school names it in "extra", for example because it is large. */
    public val onRequest: Boolean = false,
) {
    BROWSER("browser"),
    DOCUMENTS("documents"),
    NOTES("notes"),
    CAMERA("camera"),
    GALLERY("gallery"),
    CALCULATOR("calculator"),
    CLOCK("clock"),
    CALENDAR("calendar"),
    MUSIC("music"),
    YOUTUBE("youtube"),
    LOCALSEND("localsend"),
    ANIMATION("animation"),
    PAINTING("painting"),
    VIDEO_STUDIO("video-studio"),
    MUSIC_STUDIO("music-studio", onRequest = true),
}

/**
 * The school's start screen, the same on every tablet. An item is a package name or the address of a bookmark
 * (it has "://"; compare with [WebAddress.key]). What is not there or not allowed on a tablet is left out there.
 */
public data class HomeLayout(
    val dock: List<String> = emptyList(),
    /** In this order, without gaps. What does not fit on a page goes on in one of its own right after it. */
    val pages: List<List<HomeEntry>> = emptyList(),
) {
    /** All pages one after the other. */
    val entries: List<HomeEntry> get() = pages.flatten()

    /** Everything on the start screen in its order: the dock, then the pages with what is in the folders. */
    val items: List<String>
        get() = dock + entries.flatMap {
            when (it) {
                is HomeEntry.Item -> listOf(it.item)
                is HomeEntry.Folder -> it.items
            }
        }

    /** What a tablet with these [packages] and [bookmarks] leaves out. */
    public fun missing(packages: Set<String>, bookmarks: List<String>): List<String> {
        val here = packages + bookmarks.map(WebAddress::key)
        return items.filter { WebAddress.key(it) !in here }
    }
}

public sealed interface HomeEntry {
    public data class Item(val item: String) : HomeEntry

    public data class Folder(val name: String, val items: List<String>) : HomeEntry
}

/** Items as in [HomeLayout]. */
public data class AppSet(val name: String, val items: List<String>)

public data class AndroidApp(
    val packageName: String,
    val source: AppSource,
    /** SHA-256 of the signing certificate, 64 lower-case hex digits; null only for F-Droid. */
    val signer: String?,
    /** What Android hands to the app as its managed settings: Boolean, Int, String or List<String>. */
    val settings: Map<String, Any> = emptyMap(),
    /** Pupils see what this app notifies about. */
    val notifications: Boolean = false,
) {
    /** Only the names of the settings: their values may be private to the school. */
    override fun toString(): String = "AndroidApp($packageName, $source, $signer, settings=${settings.keys}, notifications=$notifications)"
}

public sealed interface AppSource {
    public data object FDroid : AppSource

    public data object SchoolServer : AppSource

    public data class Https(val url: String) : AppSource {
        override fun toString(): String = "Https(${redactAddress(url)})"
    }

    /**
     * Only for the standard list inside Guppy, no file can name it. [repository]: "owner/name" at GitHub. [file]: the APK of
     * a release, where "{version}" stands for its tag without a leading "v".
     */
    public data class GitHubRelease(val repository: String, val file: String) : AppSource
}

/** How a website opens on the start screen. */
public data class WebApp(
    val url: String,
    /** Null: the title of the bookmark. */
    val name: String? = null,
    /** Further websites that belong to it, each with its subdomains, in lower case. */
    val hosts: List<String> = emptyList(),
    /** Null: not said. Then a pupil's tablet opens a window, a teacher's the browser. */
    val open: OpenIn? = null,
)

public enum class OpenIn { WINDOW, BROWSER }

/** [webApps]: addresses of websites that open in a window of their own. */
public data class Kiosk(
    val enabled: Boolean = false,
    val packages: List<String> = emptyList(),
    val webApps: List<String> = emptyList(),
)

// --- all files

/** A complete, checked configuration. A null topic had no file. */
public class ConfigPackage(
    public val device: DeviceConfig,
    public val admin: AdminConfig,
    public val network: NetworkConfig?,
    public val classroom: ClassroomConfig?,
    public val netdrives: NetdrivesConfig?,
    public val desktop: DesktopConfig?,
    public val server: ServerConfig?,
    /** The defaults where android.json is missing. */
    public val android: AndroidConfig,
) {
    override fun toString(): String =
        "ConfigPackage($device, $admin, $network, $classroom, $netdrives, $desktop, $server, $android)"
}

/** The picture staged as "wallpaper": its size and its first bytes (at least 8). */
public class Wallpaper(public val sizeBytes: Long, public val head: ByteArray)
