# `:config` – public API

Package `io.github.wi_wissen.goldfish.config`. Pure JVM, no dependencies besides the Kotlin standard
library, safe to call from any thread, never throws for bad input. The shared files follow
`goldfish_config.py` of Goldfish OS; `android.json` follows `docs/SPEC.md`.

## Entry points

```kotlin
object GoldfishConfig {
    const val MAX_JSON_BYTES = 256 * 1024
    const val MAX_WALLPAPER_BYTES = 20 * 1024 * 1024

    /** Checks one file. Does not look at other files. */
    fun parse(fileName: String, bytes: ByteArray): ConfigResult<ConfigModel>
    fun parse(file: ConfigFile, bytes: ByteArray): ConfigResult<ConfigModel>

    /** As parse, and what only a setup asks for: both passwords themselves, the usable school key. For the status before the finish. */
    fun parseForSetup(file: ConfigFile, bytes: ByteArray): ConfigResult<ConfigModel>

    /** Checks all files together: required files, the wallpaper, "server" sources. Use this at the finish. admin: of a QR setup. */
    fun parsePackage(files: Map<ConfigFile, ByteArray>, wallpaper: Wallpaper? = null, admin: AdminConfig.Hashes? = null): ConfigResult<ConfigPackage>

    /** The problems of the staged picture, for the status before the finish. */
    fun checkWallpaper(wallpaper: Wallpaper, name: String = "wallpaper"): List<Problem>
}

enum class ConfigFile(val fileName: String, val required: Boolean, val secret: Boolean) {
    DEVICE, ADMIN, NETWORK, CLASSROOM, NETDRIVES, DESKTOP, SERVER, ANDROID;
    companion object { fun of(fileName: String): ConfigFile? }   // exact name, null: refuse the file
}

sealed interface ConfigResult<out T> {
    data class Ok<T>(val value: T) : ConfigResult<T>
    data class Invalid(val problems: List<Problem>) : ConfigResult<Nothing>   // never empty
    fun getOrNull(): T?
    val problemsOrEmpty: List<Problem>
}

/** line: 1-based, 0 = the file as a whole. en/de are sentences for people. */
data class Problem(val file: String, val line: Int, val code: ProblemCode, val en: String, val de: String) {
    fun text(german: Boolean): String     // "network.json, line 3: …"
}

enum class ProblemCode(val id: String)    // ids: see shared/config-fixtures/README.md

/** Only the size and the first bytes (8 or more) of the picture; no need to load 20 MiB. */
class Wallpaper(val sizeBytes: Long, val head: ByteArray)
```

`ConfigResult.Ok(value)` with a `when` on the model, or the typed helpers:

```kotlin
val device = GoldfishConfig.parse("device.json", bytes).getOrNull() as? DeviceConfig
```

Mapping to `docs/SETUP-PROTOCOL.md`: a problem with `code == ProblemCode.MISSING_FILE` is `missing_file`,
every other problem is `invalid_file`; `file`, `line`, `en`, `de` are copied as they are.

An unknown file name gives `Invalid` with `UNKNOWN_FILE`.

## QR setup

```kotlin
when (val result = QrSetup.open(extras.getString("guppy"), typedCode)) {   // about a second: not on the main thread
    is QrSetup.Result.Opened -> {
        val setup = result.setup                       // room, role, admin (both hashes), files (network.json, …)
        val files = setup.files + (ConfigFile.DEVICE to setup.deviceFile(typedNumber))
        GoldfishConfig.parsePackage(files, null, setup.admin) // checks it like a finish over USB
    }
    QrSetup.Result.WrongCode -> …                      // let the person type it again
    QrSetup.Result.Unreadable -> …                     // the app is older than the QR code
}
```

The format is in `docs/SETUP-PROTOCOL.md`. `AccountLook` and `GuppyLook` read and write the
appearance of a person, `.goldfish.json` and `.guppy.json`; the formats are in `shared/look-fixtures/README.md`.

`HomeLayout.toJson` writes the value of `home`, and its `fingerprint` changes only with the content. `Arrangement` is what a tablet hands to
the editor of the website (`docs/SETUP-PROTOCOL.md`), with examples in `shared/home-fixtures`.

## Models

```kotlin
sealed interface ConfigModel { val file: ConfigFile }

data class DeviceConfig(room: String, number: String, role: DeviceRole, updates: String?, loginScreen: Boolean) {
    val name: String            // "r204-07"; room and number are trimmed and lower case
}                               // "cache", "server", "daily_restart" and "keep_files" are checked but mean nothing on a tablet; loginScreen: "login" is "screen"
enum class DeviceRole { PUPIL, TEACHER }     // missing = PUPIL
// updates: null, "stable", "testing" or a Goldfish OS version such as 2026.12.20.1 (treat as null)

sealed interface AdminConfig {
    // from the installer: hash them, then drop them. "password" for teaching, "root_password" for everything; one may be missing in parse
    class Passwords(val password: String?, val mainPassword: String?)
    class Hashes(val passwordHash: String, val mainHash: String?, val bootHash: String?)   // from a school server: crypt(3), GRUB
}

data class NetworkConfig(val wifi: Wifi?)    // null: no Wi-Fi configured
class Wifi(val ssid: String, val password: String?, val hidden: Boolean)   // null password: open network
//   (Wifi.passwordStripped: true where the file names no password key at all, as in a stored copy)

class ClassroomConfig(val publicKey: SchoolPublicKey, val privateKey: SchoolKey?, val lockedKey: LockedSchoolKey?) {
    fun toBytes(): ByteArray                 // classroom.json as a tablet stores it
}
//   from a setup: "private_key". From a school server: "school_public_key" and "locked_key"
class SchoolKey {
    val privateKeyPem: String                // OpenSSH format, "\n" line ends
    val seed: ByteArray                      // 32 bytes (copy)
    val publicKey: ByteArray                 // 32 bytes (copy)
    val public: SchoolPublicKey
    companion object { fun parse(text: String): SchoolKey? }
}
class SchoolPublicKey {                      // equal if the key is
    val publicBlob: ByteArray                // SSH wire format (copy)
    val line: String                         // "ssh-ed25519 AAAA…"
    fun fingerprint(): String                // "SHA256:…" as ssh-keygen -l
}
class LockedSchoolKey {                      // encrypted with the admin password as ssh-keygen -p does; :classroom opens it
    val pem: String
    val public: SchoolPublicKey
}

data class NetdrivesConfig(val services: List<NetdriveService>)
data class NetdriveService(val name: String, val domain: String?, val drives: List<Netdrive>)
data class Netdrive(val name: String, val url: String, val personal: Boolean)
//   url: smb://, dav:// or davs://, server in lower case, may contain {user} (percent-encode the name)

data class DesktopConfig(bookmarks: List<Bookmark>, wallpaper: String?, pointer: Pointer?,
                         layout: DesktopLayout?, appearance: Appearance?)
data class Bookmark(val title: String, val url: String)
data class Pointer(val touchpadSpeed: Double?, val mouseSpeed: Double?)
enum class DesktopLayout { TASKBAR, DOCK }
data class Appearance(val style: Style?, val accent: Accent?, val wallpaper: String?)
enum class Style { LIGHT, DARK }
enum class Accent { BLUE, TEAL, GREEN, YELLOW, ORANGE, RED, PINK, PURPLE, SLATE }

class ServerConfig(val pairingKey: String, val server: String?)   // server: "r12-01", lower case

data class AndroidConfig(apps: List<AndroidApp> = emptyList(), kiosk: Kiosk = Kiosk(false, emptyList()),
                         factoryResetAccounts: List<String> = emptyList(),
                         webApps: List<WebApp> = emptyList(),
                         home: HomeLayout? = null, themedIcons: Boolean = false, appSets: List<AppSet> = emptyList())
data class AndroidApp(val packageName: String, val source: AppSource, val signer: String?,
                      val settings: Map<String, Any> = emptyMap(),   // Boolean, Int, String or List<String>
                      val notifications: Boolean = false)
//   signer: 64 lower-case hex digits without colons; null only for FDroid
sealed interface AppSource { data object FDroid; data object SchoolServer; data class Https(val url: String)
                             data class GitHubRelease(val repository: String, val file: String) }   // never from a file
data class Kiosk(val enabled: Boolean, val packages: List<String>, val webApps: List<String>)
data class WebApp(val url: String, val name: String?, val hosts: List<String>, val open: OpenIn?)
enum class OpenIn { WINDOW, BROWSER }
//   belongs to the bookmark with the same WebAddress.key(url)
data class HomeLayout(val dock: List<String>, val pages: List<List<HomeEntry>>)
//   entries: those of all pages as one list
//   items: everything in it as one list, dock first, folders at their place
sealed interface HomeEntry { data class Item(val item: String); data class Folder(val name: String, val items: List<String>) }
data class AppSet(val name: String, val items: List<String>)
//   an item is a package name or, with "://", the address of a bookmark: compare with WebAddress.key(url)

class ConfigPackage(
    val device: DeviceConfig, val admin: AdminConfig, val network: NetworkConfig?, val classroom: ClassroomConfig?,
    val netdrives: NetdrivesConfig?, val desktop: DesktopConfig?, val server: ServerConfig?,
    val android: AndroidConfig,          // the defaults where android.json is missing
)
```

## Secrets

`toString()` of `AdminConfig`, `Wifi`, `SchoolKey`, `LockedSchoolKey`, `ServerConfig`, `AppSource.Https` (query) and everything
that contains them prints `<hidden>`. A `Problem` never contains a password, a key, the user part of an
address or an address' query.

## android.json

Every key except `version` is optional. Unknown keys are refused, as in the other files.

| Key | Rule |
| --- | --- |
| `apps[].package` | Android application ID, at most 223 characters, not twice, not Guppy itself |
| `apps[].source` | `"fdroid"`, `"server"` (uploaded to the school server as APK, APKS, XAPK or APKM; needs `server.json`) or an `https://` address without user name and `#` |
| `apps[].signer` | SHA-256 of the signing certificate, 64 hex digits, with or without colons. Required unless the source is `fdroid` |
| `apps[].settings` | Optional: Android's managed settings for this app, name to value. `true`, `false`, a whole number (32 bits), a text (at most 10,000 characters) or a list of texts (at most 1,000). At most 100 settings, names of 1 to 200 characters. Not for parts of Android (`com.android.…` other than Chrome). An app ignores names it does not know. No place for passwords; messages and logs name a setting, never its value |
| `apps[].notifications` | `true`: people see the notifications of this app, and hear them. `false` (default): from Android 13 on the app may not notify at all, below it does so unseen and unheard. That also silences alarms of its own, so allow an app that has some; the clock of the tablet always keeps its alarm and timer. The same holds on teacher tablets |
| `kiosk.enabled` | `true` needs at least one entry in `kiosk.packages` or `kiosk.web_apps` |
| `kiosk.packages` | application IDs, not twice; they need not be in `apps` (preinstalled apps are fine). `io.github.wi_wissen.goldfish` stands for "Meine Dateien": without it a kiosk has no way to files, also not through the file dialog of an allowed app |
| `kiosk.web_apps` | addresses of bookmarks or `web_apps` that open in the kiosk, not twice. They always open in a window of their own, also with `"open": "browser"` and on teacher tablets, so no browser is needed. The tablet leaves out what is neither; if nothing else is in the kiosk, `parsePackage` and the web installer refuse it, and a tablet that gets it from the school server ignores the kiosk |
| `factory_reset_accounts` | Google account IDs (digits only), **not** e-mail addresses, not twice |
| `web_apps[].url` | `http://` or `https://` address without user name, not twice |
| `web_apps[].name` | name on the start screen; without it the title of the bookmark, or the name of the server |
| `web_apps[].hosts` | further websites that open in its window, such as `login.example.org`, each with its subdomains; no `*` |
| `web_apps[].open` | `"window"` or `"browser"`. Without the key: a window on tablets for pupils, the browser on teacher tablets |
| `themed_icons` | `true`: app icons as drawings in the colour of the theme; `false` (default): as the apps have them. A person may choose otherwise, until the reset or on their own drive |
| `home.dock` | at most 4 items. "Klassenraum" and "Meine Dateien" stand in front of them by themselves |
| `home.pages` | the pages of the start screen: at most 20 lists of items and folders, none empty, at most 200 entries together. In the order of the screen, without gaps; what does not fit on a screen goes on in a page of its own right after it |
| `home.pages[][].folder`, `.items` | name of the folder, and 1 to 200 items; no folder in a folder |
| `app_sets` | at most 100 sets for a teacher to choose from |
| `app_sets[].name`, `.items` | name of the set, and 1 to 200 items |
| `apps` | the whole list of apps. Not together with `add`, `remove` or `extra` |
| `add`, `remove`, `extra` | change the standard list below. `add[]` has the same keys as `apps[]`, `remove` and `extra` the names of the tables |

Every bookmark of `desktop.json` opens in a window of its own, so `web_apps` needs only the exceptions. An entry
belongs to the bookmark with the same address; `https://Anton.app` and `https://anton.app/` are the same. An entry
without a bookmark appears on the start screen of the tablets only. How the windows work: `android/app/API.md`.

An item is an application ID as in `kiosk.packages`, or the address of a bookmark: `http://` or `https://`, without a user
name; `https://Anton.app` and `https://anton.app/` are the same. In `home` an item stands once, in the dock, a page
or one folder; in a set once, but in as many sets as the school likes. Names have at most 40 characters in one line and
occur once, whatever their capitals. What is not installed, not allowed or no bookmark is no error: the tablet leaves it
out, and "Geräte-Einrichtung" names it. Nothing comes onto the
start screen by itself: every other app, also a new one, is in "Alle Apps". Without `home` Guppy shows a fixed selection
(`apps/StartPreset.kt` in the app).

The dock has room for 4 on the screen. The other numbers have no technical reason, they only guard against broken files.
What counts in the end is the size of the file, 256 KiB: enough for 100 sets of 60 apps and 200 apps on the start
screen.

```json
{
  "version": 1,
  "home": {
    "dock": ["com.brave.browser", "https://anton.app"],
    "pages": [["org.localsend.localsend_app", { "folder": "Mathe", "items": ["org.geogebra.android", "de.rwth_aachen.phyphox"] }], ["org.kiwix.kiwixmobile"]]
  },
  "app_sets": [{ "name": "Klassenarbeit", "items": ["org.geogebra.android"] }]
}
```

### The standard list

Every tablet gets the same fourteen apps, whatever its maker, also without `android.json` or with one that names no apps.
Guppy knows their addresses, signers and settings itself (`apps/StandardApps.kt` in the app).

| `remove` | App | Application ID |
| --- | --- | --- |
| `browser` | Brave, from its own address, with settings for a school | `com.brave.browser` |
| `documents` | Fossify Documents (PDF) | `org.fossify.documents` |
| `notes` | Fossify Notes | `org.fossify.notes` |
| `camera` | Fossify Camera | `org.fossify.camera` |
| `gallery` | Fossify Gallery | `org.fossify.gallery` |
| `calculator` | Fossify Calculator | `org.fossify.math` |
| `clock` | Fossify Clock | `org.fossify.clock` |
| `calendar` | Fossify Calendar | `org.fossify.calendar` |
| `music` | Fossify Music Player | `org.fossify.musicplayer` |
| `youtube` | LibreTube (videos of YouTube, without an account); it pauses while the web filter of the classroom is on | `com.github.libretube` |
| `localsend` | LocalSend | `org.localsend.localsend_app` |
| `animation` | ToonCraft (drawn animation), the newest release at GitHub | `io.github.artcraftandroid.tooncraft` |
| `painting` | ProCraft (painting), the newest release at GitHub, 330 MB, so it comes after the others | `io.github.artcraftandroid.procraft` |
| `video-studio` | CapCraft (cutting films), the newest release at GitHub, only for tablets with 64 bits | `io.github.artcraftandroid.capcraft` |

- `"add": [...]` puts apps on top. They stand in front, so a browser of the school opens the links. An entry for an app of the standard list replaces Guppy's own, for example with `"source": "server"`.
- `"remove": ["music"]` leaves some out. The names stay when Guppy changes the app behind one.
- `"extra": ["music-studio"]` brings an app that Guppy knows as well as the others, with its address, signer and rights, but does not bring by itself:

  | `extra` | App | Application ID |
  | --- | --- | --- |
  | `music-studio` | Honeydew (music studio), the newest release at GitHub, 800 MB with its sounds, so it comes last | `dev.daijro.honeydew` |

- `"apps": [...]` is the whole list instead; `"apps": []` is none.

The Fossify apps have the rights they need, so they do not ask. They open their files without the
question "open with". The apps of Android or Google for the same stay beside them. That is the same for pupils and
teachers. Nothing of the list belongs to a kiosk by
itself: only what is on the list of the kiosk opens. An app that no list names any more goes with the next reset, if
Guppy installed it.

Android hands these strings to the FRP management agent, that is Google Play services. Google documents the
`userId` of `people.get` with `people/me`, `people/<userId>`, "as an integer string". The app must
also send `com.google.android.gms.auth.FRP_CONFIG_CHANGED` to `com.google.android.gms` after
`setFactoryResetProtectionPolicy`. Google also says that new accounts may need 72 hours, and that the
protection is off while OEM unlocking is on.
<https://developer.android.com/work/dpc/security#enable_enterprise_frp>

## Differences from `goldfish_config.py`

Everything is stricter, never more lenient. Checked with 53,000 randomly damaged files against the original
(Python 3.13), and the same files against the web installer, which judges every one of them like this library:

- at most 256 KiB per file and 64 levels of nesting (the original has no limit of its own),
- messages never repeat the user name, password or query of an address, cut a value after 100 characters and
  show an object or list only as `{...}` or `[...]`,
- half a UTF-16 surrogate pair (`"\ud800"`) is a problem (the original stops with an exception),
- a malformed `[` in the server part of an address is a problem (the original stops with an exception),
- names and hashes must match to the very end; the original lets one line break at the end pass,
- `device.json` and `admin.json` are required (the original has no required files),
- `parsePackage` and `parseForSetup` refuse `admin.json` with `password_hash` and `classroom.json` with `school_public_key`
  (`NOT_ALLOWED`): the installer has the passwords and the key themselves. They want both passwords (`MISSING_KEY`).
  `parse` accepts such files: a school server hands out only the crypt(3) hashes of its passwords, with
  Goldfish OS as a rule yescrypt (`$y$`). `CryptHash.supports(hash)` says whether a tablet can take it over (otherwise
  keep the old password), `CryptHash.verify(password, hash)` checks a password. yescrypt takes 16 MiB and a moment: not
  on the main thread.

As in the original, a key that occurs twice counts with its last value.
