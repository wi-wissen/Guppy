# `:classroom` – public API

Package `io.github.wi_wissen.goldfish.classroom`. Pure JVM (no Android classes), the classroom protocol of
Goldfish OS for both roles. The code in `goldfish-os/classroom/` is authoritative; `docs/SPEC.md`, section
"Klassenraum", adds the Android part. The module does the network, the cryptography, the protocol and the
rules; the app does the screen, the input, the switches of Android and the user interface.

Everything here is thread-safe. State comes as `StateFlow`, one-off messages as `SharedFlow`. Interfaces the app
implements are called on background threads, never on the main thread. No function logs or returns a key.

```text
pupil tablet                                teacher tablet
PupilService                                Classroom
  <- PupilDevice (app: lock, blocks …)        -> state: StateFlow<ClassroomState>
  <- offerFrame() (app: MediaProjection)      -> openView(): RemoteView
  -> state: StateFlow<PupilState>             -> show: ScreenShow (offerFrame)
  -> shown: StateFlow<ShownPicture?>
```

## Before anything else

```kotlin
/** Call once, before the first PupilService or Classroom. Android's own provider "BC" is a cut-down one without
 *  Ed25519; this puts the complete Bouncy Castle in its place, in this process. From Application.attachBaseContext,
 *  not onCreate: content providers start in between, and TLS on another thread fails during the exchange. */
object ClassroomCrypto { fun install() }

/** Ed25519 key of this tablet. Pupil: the SSH host key. Make it once, keep `seed` encrypted (Android Keystore). */
class DeviceKey(seed: ByteArray) {            // 32 bytes
    val seed: ByteArray
    val publicKeyLine: String                 // "ssh-ed25519 AAAA…"
    companion object { fun generate(): DeviceKey }
}
```

```kotlin
/** What a pupil tablet proves its name with. The school server makes it; without one the tablet signs once itself. */
object HostCertificate {
    fun sign(school: SchoolKey, hostKey: DeviceKey, name: String): String
    /** For exactly this key and name, signed by the school, without an end. */
    fun isValid(certificate: String, school: SchoolPublicKey, hostKey: DeviceKey, name: String): Boolean
}

/** The key a school server has locked with its admin password, or null: another password. Slow on purpose (bcrypt). */
fun LockedSchoolKey.open(password: String): SchoolKey?
```

The school's key is `SchoolPublicKey`, `SchoolKey` and `LockedSchoolKey` of `:config` (`ClassroomConfig`). Only a teacher tablet needs the private one.

## Vocabulary

```kotlin
/** Switches that stay on until switched off or until a restart. id = command and state key of the protocol. */
enum class Block(val id: String) { INTERNET, WEBFILTER, DRIVES, LOCALSEND, STORAGE, MEDIA }

/** What a device offers ("features"). A device that sends no list has Feature.LEGACY (Goldfish OS before the list). */
enum class Feature(val id: String) {
    LOCK, INTERNET, WEBFILTER, DRIVES, LOCALSEND, STORAGE, MEDIA, REBOOT, RESET, KIOSK, SIGN, SHOW, CONTROL,
    POWEROFF, WAKE;                           // Goldfish OS only
    companion object { val LEGACY: Set<Feature>; val ANDROID: Set<Feature> }
}

enum class Sign(val id: String, val en: String, val de: String) {
    QUESTION, THUMBS_UP, THUMBS_DOWN, DONE, BREAK, SLOWER, FASTER    // the order of the menu
}
enum class ViewMode { WATCH, CONTROL }
enum class ShowMode { FULLSCREEN, WINDOW }
enum class PictureState { OK, OFF, STARTING, NONE, PAUSED }          // of the overview picture

data class KioskApp(val packageName: String, val label: String)
data class KioskPage(val address: String, val label: String)                    // a website
/** pages: the bookmarks of the school; one alone may be all that stays. icons: the tablet has PupilDevice.kioskIcon. */
data class KioskOffers(val home: Boolean = false, val sets: List<String> = emptyList(), val pages: List<KioskPage> = emptyList(), val icons: Boolean = false)
const val KIOSK_ICON_SIZE = 64
/** A wish has home, or set, or packages and addresses. In force, packages and addresses say what home or set stands for. */
data class Restriction(val packages: List<String> = emptyList(), val addresses: List<String> = emptyList(),
                       val set: String = "", val home: Boolean = false) { val isEmpty: Boolean }

/** Settings of the web filter, always clean (WebfilterSettings.clean and .site drop what is not valid). */
class WebfilterSettings(val mode: Mode, val categories: Set<Category>, val block: List<String>, val allow: List<String>) {
    enum class Mode { BLOCK, ALLOW }
    enum class Category { AI, GAMES }
    companion object {
        val DEFAULT: WebfilterSettings
        fun site(text: String): String?        // "https://www.Example.org/a/?b" -> "example.org/a"
        fun shown(entry: String): String       // umlauts instead of xn--
        fun parse(json: String): WebfilterSettings?      // to keep them on the teacher tablet
    }
    fun toJson(): String
}

/** The values for Chrome's managed configuration (DevicePolicyManager.setApplicationRestrictions). */
class ChromePolicy {
    val urlBlocklist: List<String>             // URLBlocklist; Chrome takes a change at once
    val urlAllowlist: List<String>             // URLAllowlist
    val searchUrl: String?                     // DefaultSearchProviderSearchURL; null: leave the search alone
    val incognitoModeAvailability: Int         // 1 = off. Chrome reads it at its start only: set it always
    companion object {
        fun of(settings: WebfilterSettings, lists: CategoryLists = CategoryLists.BUNDLED): ChromePolicy
        val OFF: ChromePolicy
    }
}
/** The websites of the categories "ai" and "games"; a copy comes with the module, a newer one can be parsed. */
class CategoryLists { companion object { val BUNDLED: CategoryLists; fun parse(ai: String, games: String): CategoryLists? } }

/** A picture: 0xAARRGGBB, row after row without gaps, as Bitmap.getPixels / setPixels use it. The array must not
 *  change afterwards. */
class Frame(val pixels: IntArray, val width: Int, val height: Int) {
    companion object {
        /** From ImageReader's RGBA_8888 plane. */
        fun fromRgba(buffer: ByteBuffer, width: Int, height: Int, rowStride: Int): Frame
    }
}

/** JPEG with Android's Bitmap. Called from several threads. */
interface JpegCodec {
    fun encode(pixels: IntArray, width: Int, height: Int, quality: Int): ByteArray
    /** `jpeg` is a JPEG of exactly width x height (the module has read its header). null: damaged. */
    fun decode(jpeg: ByteArray, width: Int, height: Int): IntArray?
}
```

## Pupil side

```kotlin
class PupilConfig(
    val name: String,                          // DeviceConfig.name
    val room: String,
    val seat: String,                          // DeviceConfig.number
    val schoolKey: SchoolPublicKey,
    val hostKey: DeviceKey,
    val certificate: String,                   // HostCertificate, for hostKey and name; else IllegalArgumentException
    val boot: String,                          // changes with every start of the tablet: Settings.Global.BOOT_COUNT
    val features: Set<Feature> = Feature.ANDROID,
    val kioskApps: List<KioskApp> = emptyList(),   // what the teacher may choose for the kiosk
    val kioskOffers: KioskOffers = KioskOffers(),  // start page, lists of the school, websites
    val port: Int = 47100,                     // 0: a free one (tests)
    val lanOnly: Boolean = true,               // refuses addresses that are not private
)

/** What the app does. Called one after the other on one background thread, so a call may take a moment. */
interface PupilDevice {
    fun setLocked(on: Boolean)
    /** Returns whether the block is in force afterwards; only that is reported. settings: only for WEBFILTER. */
    fun setBlock(block: Block, on: Boolean, settings: WebfilterSettings?): Boolean
    fun reboot()                               // the goodbye has been sent
    fun reset()                                // same as "Zurücksetzen" on the start screen
    /** Checked: only what kioskApps and kioskOffers have, 1..480 minutes. Empty: end it. Returns what is in force afterwards. */
    fun setKiosk(wanted: Restriction, minutes: Int): Restriction
    /** Icon of a package or address of kioskApps and kioskOffers: 64 x 64 pixels (ARGB), null: none. Only with KioskOffers.icons, on a thread of its own. */
    fun kioskIcon(item: String): IntArray? = null
    /** Show a notice "Neustart in 60 Sekunden" (command of the school server); reboot() follows by itself. */
    fun notifyReboot(seconds: Int)
    fun checkForUpdates()
    /** WebP of quality 60; the picture is already scaled (longer side 480). Called on a thread of its own. */
    fun encodeThumbnail(thumbnail: Frame): ByteArray?
    /** Input of a teacher who controls. Never called while locked or in ViewMode.WATCH. */
    fun input(event: RemoteInput)
}

sealed interface RemoteInput {                 // coordinates: pixels of the frame offered last
    data class Tap(val x: Int, val y: Int) : RemoteInput
    data class LongPress(val x: Int, val y: Int) : RemoteInput            // the right button
    /** A finished swipe: the points with their time in ms since the first. */
    data class Swipe(val points: List<Point>) : RemoteInput { data class Point(val x: Int, val y: Int, val atMs: Long) }
    data class Scroll(val x: Int, val y: Int, val dx: Int, val dy: Int) : RemoteInput   // steps, down and right positive
    data class Text(val text: String) : RemoteInput                      // to insert at the cursor
    data class Key(val key: SpecialKey, val ctrl: Boolean, val alt: Boolean, val shift: Boolean) : RemoteInput
}
enum class SpecialKey { BACK, HOME, RECENTS, ENTER, BACKSPACE, DELETE, TAB, LEFT, RIGHT, UP, DOWN, PAGE_UP, PAGE_DOWN,
    LINE_START, LINE_END, SELECT_ALL, COPY, CUT, PASTE, UNDO }            // Esc is BACK

class PupilService(config: PupilConfig, device: PupilDevice, jpeg: JpegCodec) : AutoCloseable {
    val state: StateFlow<PupilState>
    /** The teacher's screen while it is shown, else null. Newest picture; keep the last one until the next. */
    val shown: StateFlow<ShownPicture?>

    fun start()                                // listens; throws IOException if the port is taken
    fun close()                                // says goodbye, ends all connections

    /** What the capture has to deliver now: watch state.capture. Frames in any number; the module limits. */
    fun offerFrame(frame: Frame)
    fun setPicture(state: PictureState)        // OFF: the screen is off, STARTING, NONE: no capture possible, OK
    fun setSign(sign: Sign?): Boolean          // false: no teacher is connected
    fun setUser(name: String)                  // "Meine Dateien"; "" = guest
    fun blockChanged(block: Block, on: Boolean)    // changed by something else than setBlock
    fun setPrivate(on: Boolean)                // the device setup is open: neutral picture, no input, picture = "private"
    fun lockChanged(on: Boolean)               // the lock page came or went by something else than setLocked
    fun kioskChanged(inForce: Restriction)   // the kiosk in force changed by something else than setKiosk
    fun kioskEnded()                           // the time is over: the app ends the kiosk itself
    fun closeShownWindow()                     // the pupil closed the window
    fun networkChanged()                       // announce again (ConnectivityManager callback)
}

data class PupilState(
    val connected: Boolean,                    // a teacher is connected: signs are possible
    val viewed: Boolean,                       // "Fernansicht aktiv"
    val controlled: Boolean,                   // "Fernsteuerung aktiv"
    val locked: Boolean,
    val blocks: Set<Block>,
    val kiosk: Restriction,
    val showing: ShowMode?,                    // the teacher shows the screen; FULLSCREEN covers everything, also the lock
    val sign: Sign?,
    val capture: CaptureDemand,
)
enum class CaptureDemand { NONE, OVERVIEW, FULL }   // NONE: stop the capture. OVERVIEW: at most 1 a second. FULL: 5
class ShownPicture(val frame: Frame, val mode: ShowMode, val teacher: String)
```

After a restart everything starts unlocked and unblocked: the app creates a new `PupilService` and undoes what the
last one left (`setBlock(…, false, null)` is **not** called for that). `reset()` keeps the lock and the blocks. When the app process or the
service alone was restarted, pass what is in force with `blockChanged`, `lockChanged` and `kioskChanged` before `start()`;
later pass on every change that did not come from the service. While `showing` is `FULLSCREEN` no input reaches the
tablet, as with the lock. Call `setPrivate(true)` before the device setup shows anything and `setPrivate(false)`
when it is gone; the pictures come back a second later. The note "Fernansicht aktiv" depends on `viewed` alone: a large view may be open without
`connected`.

A `PupilService` uses the multicast address 224.0.0.251: hold a `WifiManager.MulticastLock` while it runs.

## Teacher side

```kotlin
sealed interface TeacherPermission {
    /** A fixed teacher tablet ("role": "teacher"). */
    class WithSchoolKey(val schoolKey: SchoolKey) : TeacherPermission
    /** After the sign-in at the school server; ends by itself at validUntil. */
    class WithCertificate(val key: DeviceKey, val certificate: String, val schoolPublicKey: String) : TeacherPermission {
        val validUntil: Instant                // throws IllegalArgumentException for a certificate that does not fit
    }
}

class ClassroomSettings(
    val permission: TeacherPermission,
    val ownName: String,                       // never shown as a device
    val room: String,                          // first selected
    val rooms: List<String> = emptyList(),
    val webfilter: WebfilterSettings = WebfilterSettings.DEFAULT,
    val known: List<KnownDevice> = emptyList(),   // from the last time: ClassroomState.known
)

class Classroom(settings: ClassroomSettings, jpeg: JpegCodec) : AutoCloseable {
    val state: StateFlow<ClassroomState>
    val events: SharedFlow<ClassroomEvent>
    val show: ScreenShow

    fun start()
    fun close()
    fun selectRoom(room: String)
    fun setOverviewVisible(visible: Boolean)   // onStart/onStop, and false while the large view is in front
    fun networkChanged()

    /** The switch of the room: every device, also one that comes (back) later. */
    fun setRoom(switch: RoomSwitch, on: Boolean)
    /** One device; it keeps this after a restart. */
    fun setDevice(name: String, switch: RoomSwitch, on: Boolean)
    fun setWebfilter(settings: WebfilterSettings)

    // names = null: every device of the room that offers it. Returns the devices it was sent to.
    fun reboot(names: Collection<String>? = null): List<String>
    fun powerOff(names: Collection<String>? = null): List<String>
    fun reset(names: Collection<String>? = null): List<String>
    fun kiosk(names: Collection<String>?, wanted: Restriction, minutes: Int): List<String>   // Restriction.NONE: end it
    val kioskIcons: StateFlow<Map<String, IntArray>>            // by package or address, 64 x 64 pixels (ARGB)
    fun askKioskIcons(names: Collection<String>? = null)       // when the choice opens; what is known is not asked again
    fun clearSigns(names: Collection<String>? = null)

    fun openView(name: String, mode: ViewMode): RemoteView
    fun clearMark(name: String)
    fun wake(names: Collection<String>? = null): List<String>      // Wake-on-LAN, Goldfish OS only
}

sealed interface RoomSwitch { data object Lock : RoomSwitch; data class Blocked(val block: Block) : RoomSwitch }

data class ClassroomState(
    val room: String, val rooms: List<String>,
    val devices: List<ClassroomDevice>,        // sorted by seat
    val switches: Map<RoomSwitch, SwitchState>,
    val webfilter: WebfilterSettings,
    val permissionEnded: Boolean,              // the certificate has expired; everything is disconnected
    val known: List<KnownDevice>,              // keep these for the next start
)
/** count: null while all connected devices agree with the switch, else "3 von 8". */
data class SwitchState(val on: Boolean, val count: Count?) { data class Count(val on: Int, val of: Int) }
/** Goldfish devices that can be switched on; they keep a tile (GONE, canWake) while they are off. */
data class KnownDevice(val name: String, val room: String, val seat: String, val macs: List<String>)

data class ClassroomDevice(
    val name: String, val room: String, val seat: String,
    val connection: Connection,                // CONNECTING, CONNECTED, UNREACHABLE, ASLEEP, GONE
    val platform: String,                      // "android", "goldfish" (also where the device says nothing)
    val features: Set<Feature>,                // hide what is missing
    val locked: Boolean, val blocks: Set<Block>, val kiosk: Restriction, val kioskApps: List<KioskApp>, val kioskOffers: KioskOffers,
    val sign: Sign?, val signOrder: Int?,      // 1, 2, …
    val user: String,
    val picture: PictureState, val thumbnail: Thumbnail?,
    val shown: ShowMode?,                      // the device shows the teacher's screen
    val mark: Mark?,                           // NEW, RESTARTED until openView or clearMark
    val canWake: Boolean,
)
/** WebP, PNG or JPEG; the size is read from the header and checked (at most 4096 x 4096, 2 MiB). */
class Thumbnail(val bytes: ByteArray, val width: Int, val height: Int)

sealed interface ClassroomEvent {
    data class DeviceAdded(val name: String); data class DeviceRestarted(val name: String)
    data class SignRaised(val name: String, val seat: String, val sign: Sign)
    data class Reapplied(val name: String, val switches: List<RoomSwitch>, val kiosk: Boolean)     // "wieder gesperrt"
    data class WebfilterEvaded(val name: String)     // Firefox ran without the web filter and was closed
}

/** The large view. It connects again by itself until it is closed. */
class RemoteView : AutoCloseable {
    val name: String
    val mode: ViewMode
    val frame: StateFlow<Frame?>               // null until the first complete picture
    val status: StateFlow<Status>              // CONNECTING, OPEN, CLOSED
    // Only in ViewMode.CONTROL, else ignored. Coordinates in pixels of `frame`. They send: not on the main thread.
    fun pointer(x: Int, y: Int, buttons: Set<Button> = emptySet())      // LEFT, MIDDLE, RIGHT held
    fun scroll(x: Int, y: Int, dx: Int, dy: Int)
    fun text(text: String)
    fun key(keysym: Int, down: Boolean)                                 // X11 keysym
    fun releaseAll()                           // focus lost
}

/** Shows this tablet's screen. Encoded once for all receivers, at most 2 Mbit/s for each. */
class ScreenShow {
    val state: StateFlow<State>                // active, mode, receivers (count)
    fun start(mode: ShowMode, names: Collection<String>? = null)       // null: the room, also devices that come later
    fun stop(names: Collection<String>? = null)
    fun offerFrame(frame: Frame)               // from MediaProjection, about 5 a second
}
```

## Finding devices

`PupilService` and `Classroom` bring their own mDNS (`_goldfish-classroom._tcp`, TXT `room`, `seat`, `boot`,
`v=1`), on every private IPv4 network of the tablet. Goldfish OS announces over IPv4 and IPv6 and looks for IPv4
first, so IPv4 is enough. Both need a `WifiManager.MulticastLock` while they run. A name that somebody else has is
tried again every 10 seconds, never changed: the host certificate is for this name.

`SchoolServerFinder` finds the school server (`_goldfish-server._tcp`) the same way, for `:server`:
`ServerSync(device, SchoolServerFinder())`. It needs the `MulticastLock` as well.

## Additions to the protocol

Both directions stay compatible: an unknown key or command is ignored, a missing one means the scope before.

| Where | Addition |
| --- | --- |
| `state` | `"platform": "android"`, `"features": ["lock", …]` (specification) |
| `state` | `"kiosk": ["org.example.app"]`: the apps of the kiosk in force, empty: none |
| `state` | `"kiosk_apps": [{"package": "org.example.app", "name": "Example"}]`: what can be chosen, at most 60 |
| `state` | `"picture": "private"`: the device setup is open. Pictures are neutral, input is refused |
| command | `{"cmd": "reset"}` |
| command | `{"cmd": "kiosk", "packages": ["…"], "minutes": 60}`; empty `packages` ends it |
| `state` | `"kiosk_offers": {"home": true, "sets": ["Klassenarbeit"], "pages": [{"address": "https://…", "name": "…"}]}`: what else can be chosen: the start page, at most 100 lists of the school by name, at most 40 websites |
| `state` | `"icons": true` in `kiosk_offers`: the tablet answers the question for icons |
| command | `{"cmd": "kiosk-icons", "packages": ["…"], "addresses": ["…"]}`: a new question replaces the one before |
| message | `{"type": "icon", "package": "…"}` or `"address"`, with 64 x 64 pixels of 4 bytes (red, green, blue, opacity); nothing for an item without an icon |
| `state` | `"incomplete": ["files"]`: a block in force does not hold completely, and why (`PupilService.setGap`); a word that is not known is a warning, too |
| `state` | `"kiosk_addresses": […]`, `"kiosk_set": "Klassenarbeit"`, `"kiosk_home": true`: in force, beside `kiosk` |
| command | `{"cmd": "kiosk", "home": true}`, `{"cmd": "kiosk", "set": "Klassenarbeit"}`, or `"addresses": […]` beside `packages` |

Only the tablet knows what is in a list of the school; the teacher's device names it. A tablet without `kiosk_offers`
would take `home` or `set` for the end of the kiosk, so it is not sent one. A name or an address that a tablet does not
offer changes nothing. The restriction stays when the teacher's connection ends, until its time is over or the tablet restarts.
After a restart the teacher's device puts it back for the time that is left, as it does with the lock and the blocks
(`ClassroomEvent.Reapplied.kiosk`), unless somebody has lifted it before.

`kiosk` and `kiosk_apps` in the state go beyond the two fields of the specification: without them a teacher would
have to type package names and could not see that a kiosk is on.

## Limits

One line 64 KiB, data 8 MiB (as Goldfish OS), overview picture 2 MiB, JSON 32 levels, picture of the large view
8192 on a side and 16.7 million pixels, 8 connections that have not signed in yet (20 seconds each), 16 that have.
Every size from the network is checked before memory is reserved for it.

## Differences from Goldfish OS

- A connection that was opened with a certificate ends with the certificate, not only at the next sign-in.
- Two capture demands instead of one: `OVERVIEW` may use less work than `FULL`.
- With the category "AI", Chrome cannot lead `duckduckgo.com` to `noai.duckduckgo.com` as the Firefox extension does:
  the first is blocked, and `searchUrl` makes the second the search of the address bar.

## Tests

`./gradlew :classroom:test` needs nothing but a JDK; what is missing for the interoperability tests is skipped. All of
them, as `.github/workflows/classroom.yml` runs them:

```sh
# Ubuntu: avahi-daemon avahi-utils dbus openssh-server python3-gi python3-pil
ssh-keygen -q -t ed25519 -N "" -f /tmp/key
sudo android/classroom/src/test/goldfish/device.sh ../goldfish-os /tmp/key &   # a real pupil device of Goldfish OS
# GUPPY_LOAD=1 adds the load test: 800 devices, 32 of them in the room,
# and 800 tablets at a school server (at 127.0.0.4, beside the ones of :server)
GUPPY_INTEROP=required GUPPY_GOLDFISH_KEY=/tmp/key GOLDFISH_OS=$PWD/../goldfish-os ./gradlew :classroom:test
```
