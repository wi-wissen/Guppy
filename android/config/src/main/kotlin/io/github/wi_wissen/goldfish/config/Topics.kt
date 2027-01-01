// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import io.github.wi_wissen.goldfish.config.ProblemCode.DUPLICATE
import io.github.wi_wissen.goldfish.config.ProblemCode.EMPTY
import io.github.wi_wissen.goldfish.config.ProblemCode.EXAMPLE
import io.github.wi_wissen.goldfish.config.ProblemCode.KEY_FORMAT
import io.github.wi_wissen.goldfish.config.ProblemCode.VALUE

// The checks of the files Goldfish OS has too: the same rules, order and texts as goldfish_config.py.
// Every function adds its problems to the Checker and returns a model; the model only counts if there
// are no problems.

private const val EXAMPLE_ADMIN_PASSWORD = "change-me"
/** Wrong entries lock nobody out for good, so the length has to do it. For both passwords. */
public const val ADMIN_PASSWORD_MIN: Int = 12

private const val EXAMPLE_SCHOOL_KEY = "generate-me"

private val NAME_PART = Regex("[a-z0-9]+")
private val UPDATE_VERSION = Regex("[0-9]{4}\\.[0-9]{2}\\.[0-9]{2}\\.[1-9][0-9]*")
private val PASSWORD_HASH = Regex("\\$(y|gy|7|2b|6|5)\\$[./0-9A-Za-z$=]{8,400}")
private val BOOT_HASH = Regex("grub\\.pbkdf2\\.sha512\\.[0-9]{1,7}\\.[0-9A-F]{16,256}\\.[0-9A-F]{16,256}")
private val WALLPAPER_ID = Regex("[a-z0-9][a-z0-9-]*")
private val DOMAIN = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")
private val PAIRING_KEY = Regex("[A-Za-z0-9+/]{43}=")
private val SERVER_NAME = Regex("[a-z0-9]+-[a-z0-9]+")

private fun length(text: String) = text.codePointCount(0, text.length)

internal fun Checker.addAt(parent: Node.Obj, key: String, code: ProblemCode, en: String, de: String) =
    add(parent.entries.getValue(key), code, en, de)

internal fun Checker.oneOfTwo(root: Node.Obj, key: String, first: String, second: String): String? {
    val value = text(root, key) ?: return null
    if (value == first || value == second) return value
    addAt(
        root, key, VALUE,
        "\"$key\" is \"$first\" or \"$second\", not \"${echo(value)}\".",
        "\"$key\" ist \"$first\" oder \"$second\", nicht \"${echo(value)}\".",
    )
    return null
}

private val DAILY_RESTARTS = listOf("school", "on", "off")
private val KEEP_LIMITS = listOf("session_mb" to 1..100_000, "days" to 1..365, "disk_percent" to 1..50)

/** Which files of the shared account Goldfish OS keeps after its reset. Means nothing on a tablet. */
private fun checkKeepFiles(c: Checker, root: Node.Obj, choices: List<String>) {
    val keep = c.obj(root, "keep_files") ?: return
    c.keys(keep, listOf("keep") + KEEP_LIMITS.map { it.first }, required = listOf("keep"))
    val choice = c.text(keep, "keep")
    if (choice != null && choice !in choices) {
        val names = choices.dropLast(1).joinToString { "\"$it\"" }
        c.addAt(
            keep, "keep", VALUE,
            "\"keep\" is $names or \"${choices.last()}\", not \"${echo(choice)}\".",
            "\"keep\" ist $names oder \"${choices.last()}\", nicht \"${echo(choice)}\".",
        )
    }
    for ((key, range) in KEEP_LIMITS) {
        val value = c.number(keep, key) ?: continue
        if (value >= range.first && value <= range.last && value % 1 == 0.0) continue
        c.addAt(
            keep, key, VALUE,
            "\"$key\" is a whole number from ${range.first} to ${range.last}.",
            "\"$key\" ist eine ganze Zahl von ${range.first} bis ${range.last}.",
        )
    }
}

internal fun checkDevice(c: Checker, root: Node.Obj): DeviceConfig {
    c.keys(
        root, listOf("version", "room", "number", "role", "login", "daily_restart", "keep_files", "cache", "server", "updates"),
        required = listOf("room", "number"),
    )
    c.bool(root, "cache")
    c.bool(root, "server")
    val role = c.oneOfTwo(root, "role", "teacher", "pupil")
    val login = c.oneOfTwo(root, "login", "automatic", "screen")
    val daily = c.text(root, "daily_restart")
    if (daily != null && daily !in DAILY_RESTARTS) {
        c.addAt(
            root, "daily_restart", VALUE,
            "\"daily_restart\" is \"school\", \"on\" or \"off\", not \"${echo(daily)}\".",
            "\"daily_restart\" ist \"school\", \"on\" oder \"off\", nicht \"${echo(daily)}\".",
        )
    }
    checkKeepFiles(c, root, DAILY_RESTARTS)
    val updates = c.text(root, "updates")
    if (updates != null && updates != "stable" && updates != "testing" && !UPDATE_VERSION.matches(updates)) {
        c.addAt(
            root, "updates", VALUE,
            "\"updates\" is \"stable\", \"testing\" or a version such as 2026.12.20.1, not \"${echo(updates)}\".",
            "\"updates\" ist \"stable\", \"testing\" oder eine Version wie 2026.12.20.1, nicht \"${echo(updates)}\".",
        )
    }
    val parts = listOf("room", "number").map { key ->
        val value = c.text(root, key)?.pyStrip()?.lowercase()
        if (value != null && !NAME_PART.matches(value)) {
            c.addAt(
                root, key, VALUE,
                "\"$key\" may only contain letters a-z and digits.",
                "\"$key\" darf nur Buchstaben a-z und Ziffern enthalten.",
            )
        }
        value.orEmpty()
    }
    val lengths = listOf("room", "number").map { key -> (root.entries[key] as? Node.Str)?.let { length(it.value.pyStrip()) } }
    if (lengths.all { it != null } && lengths.sumOf { it ?: 0 } > 62) {
        c.add(
            root, VALUE,
            "the device name <room>-<number> is longer than 63 characters.",
            "der Gerätename <Raum>-<Nummer> ist länger als 63 Zeichen.",
        )
    }
    return DeviceConfig(parts[0], parts[1], if (role == "teacher") DeviceRole.TEACHER else DeviceRole.PUPIL, updates, loginScreen = login == "screen")
}

internal fun checkAdmin(c: Checker, root: Node.Obj): AdminConfig {
    if ("password_hash" in root.entries && "password" !in root.entries) {
        c.keys(root, listOf("version", "password_hash", "root_hash", "boot_hash"), required = listOf("password_hash"))
        val (hash, mainHash) = listOf("password_hash", "root_hash").map { key ->
            c.text(root, key)?.also {
                if (!PASSWORD_HASH.matches(it)) {
                    c.addAt(root, key, VALUE, "\"$key\" is not a password hash.", "\"$key\" ist kein Passwort-Hash.")
                }
            }
        }
        val boot = c.text(root, "boot_hash")
        if (boot != null && !BOOT_HASH.matches(boot)) {
            c.addAt(
                root, "boot_hash", VALUE,
                "\"boot_hash\" is not a boot menu password hash.",
                "\"boot_hash\" ist kein Hash eines Startmenü-Passworts.",
            )
        }
        return AdminConfig.Hashes(hash.orEmpty(), mainHash, boot)
    }
    // A file may hold one of them only; whoever sets the tablet up types the other one.
    val names = listOf("password", "root_password")
    c.keys(root, listOf("version") + names)
    val values = names.associateWith { c.text(root, it) }
    if (names.none { it in root.entries }) {
        c.add(root, ProblemCode.MISSING_KEY, "\"password\" is missing.", "\"password\" fehlt.")
    }
    for ((key, value) in values) {
        if (value == EXAMPLE_ADMIN_PASSWORD) {
            c.addAt(
                root, key, EXAMPLE,
                "\"$key\" is still the example value \"change-me\".",
                "\"$key\" ist noch der Beispielwert \"change-me\".",
            )
        } else if (value != null && length(value) < ADMIN_PASSWORD_MIN) {
            c.addAt(
                root, key, VALUE,
                "\"$key\" needs at least $ADMIN_PASSWORD_MIN characters.",
                "\"$key\" braucht mindestens $ADMIN_PASSWORD_MIN Zeichen.",
            )
        }
    }
    val (password, mainPassword) = names.map(values::get)
    if (password != null && password != EXAMPLE_ADMIN_PASSWORD && password == mainPassword) {
        c.addAt(
            root, "root_password", DUPLICATE,
            "\"root_password\" is the same as \"password\".",
            "\"root_password\" ist dasselbe wie \"password\".",
        )
    }
    return AdminConfig.Passwords(password, mainPassword)
}

internal fun checkNetwork(c: Checker, root: Node.Obj): NetworkConfig {
    c.keys(root, listOf("version", "wifi"))
    val wifi = c.obj(root, "wifi") ?: return NetworkConfig(null)
    c.keys(wifi, listOf("ssid", "password", "hidden"), required = listOf("ssid"))
    val ssid = c.text(wifi, "ssid")
    if (ssid != null && ssid.toByteArray().size > 32) {
        c.addAt(
            wifi, "ssid", VALUE,
            "the Wi-Fi name is longer than 32 bytes.", "der WLAN-Name ist länger als 32 Byte.",
        )
    }
    val password = c.text(wifi, "password", allowEmpty = true)
    if (!password.isNullOrEmpty() && length(password) !in 8..63) {
        c.addAt(
            wifi, "password", VALUE,
            "a WPA Wi-Fi password has 8 to 63 characters (\"\" for an open network).",
            "ein WPA-WLAN-Passwort hat 8 bis 63 Zeichen (\"\" für ein offenes Netz).",
        )
    }
    val hidden = c.bool(wifi, "hidden") ?: false
    return NetworkConfig(Wifi(ssid.orEmpty(), password?.ifEmpty { null }, hidden, "password" !in wifi.entries))
}

/** The form a school server hands out and a tablet stores. Not for a setup. */
private fun checkSharedKey(c: Checker, root: Node.Obj): ClassroomConfig? {
    c.keys(root, listOf("version", "school_public_key", "locked_key", "private_key"), required = listOf("school_public_key"))
    fun <T> part(name: String, parse: (String) -> T): T? {
        val text = c.text(root, name) ?: return null
        return try {
            parse(text)
        } catch (error: SchoolKey.FormatException) {
            c.addAt(root, name, KEY_FORMAT, "\"$name\": ${error.en}", "\"$name\": ${error.de}")
            null
        }
    }
    val public = part("school_public_key", SchoolPublicKey::parseOrThrow)
    val locked = part("locked_key", LockedSchoolKey::parseOrThrow)
    val private = part("private_key", SchoolKey::parseOrThrow)
    if (setOfNotNull(public, locked?.public, private?.public).size > 1) {
        c.addAt(
            root, "school_public_key", KEY_FORMAT,
            "the parts belong to different keys.", "die Teile gehören zu verschiedenen Schlüsseln.",
        )
    }
    return public?.let { ClassroomConfig(it, private, locked) }
}

internal fun checkClassroom(c: Checker, root: Node.Obj): ClassroomConfig? {
    if ("school_public_key" in root.entries) return checkSharedKey(c, root)
    c.keys(root, listOf("version", "private_key"), required = listOf("private_key"))
    val key = c.text(root, "private_key") ?: return null
    if (key.pyStrip() == EXAMPLE_SCHOOL_KEY) {
        c.addAt(
            root, "private_key", EXAMPLE,
            "\"private_key\" is still the example value. Generate the school key with the configuration " +
                "editor (\"Generate key\").",
            "\"private_key\" ist noch der Beispielwert. Den Schulschlüssel mit dem Konfigurationseditor " +
                "erzeugen (\"Schlüssel erzeugen\").",
        )
        return null
    }
    return try {
        SchoolKey.parseOrThrow(key).let { ClassroomConfig(it.public, it) }
    } catch (error: SchoolKey.FormatException) {
        c.addAt(root, "private_key", KEY_FORMAT, "\"private_key\": ${error.en}", "\"private_key\": ${error.de}")
        null
    }
}

/** [root] may also be the bare list of services, the form of Goldfish OS before "version". */
internal fun checkNetdrives(c: Checker, root: Node): NetdrivesConfig? {
    if (root is Node.Arr) return NetdrivesConfig(checkServices(c, root, bare = true))
    val file = c.asObject(null, root) ?: return null
    c.version(file)
    c.keys(file, listOf("version", "services"), required = listOf("services"))
    val services = c.list(file, "services") ?: return null
    return NetdrivesConfig(checkServices(c, services, bare = false))
}

private fun checkServices(c: Checker, services: Node.Arr, bare: Boolean): List<NetdriveService> {
    if (services.items.isEmpty()) {
        c.add(
            services, EMPTY,
            "${if (bare) "the list" else "\"services\""} is empty (leave the file out for no network drives).",
            "${if (bare) "die Liste" else "\"services\""} ist leer (ohne Netzlaufwerke die Datei weglassen).",
        )
    }
    val names = HashSet<String>()
    val personal = ArrayList<Node>()
    val result = ArrayList<NetdriveService>()
    services.items.forEachIndexed { index, item ->
        val service = c.asObject(index.toString(), item) ?: return@forEachIndexed
        c.keys(service, listOf("name", "domain", "drives"), required = listOf("name", "drives"))
        val name = c.text(service, "name")
        if (name != null && !names.add(name)) {
            c.addAt(
                service, "name", DUPLICATE,
                "the service \"${echo(name)}\" is listed twice.",
                "der Dienst \"${echo(name)}\" steht doppelt in der Liste.",
            )
        }
        val domain = c.text(service, "domain")
        if (domain != null && !DOMAIN.matches(domain)) {
            c.addAt(
                service, "domain", VALUE,
                "\"${echo(domain)}\" is not a domain name (letters, digits, \".\", \"-\").",
                "\"${echo(domain)}\" ist kein Domänenname (Buchstaben, Ziffern, \".\", \"-\").",
            )
        }
        val drives = c.list(service, "drives") ?: return@forEachIndexed
        if (drives.items.isEmpty()) c.add(drives, EMPTY, "\"drives\" is empty.", "\"drives\" ist leer.")
        result += NetdriveService(
            name.orEmpty(), domain,
            drives.items.mapIndexedNotNull { number, drive -> checkDrive(c, number, drive, personal) },
        )
    }
    for (node in personal.drop(1)) {
        c.add(
            node, DUPLICATE,
            "only one drive can be the personal one (\"personal\": true).",
            "nur ein Laufwerk kann das persönliche sein (\"personal\": true).",
        )
    }
    return result
}

private fun checkDrive(c: Checker, index: Int, item: Node, personal: MutableList<Node>): Netdrive? {
    val drive = c.asObject(index.toString(), item) ?: return null
    c.keys(drive, listOf("name", "url", "personal"), required = listOf("name", "url"))
    val name = c.text(drive, "name")
    val url = c.text(drive, "url")
    if (url != null) checkDriveUrl(c, drive.entries.getValue("url"), url)
    val own = c.bool(drive, "personal") ?: false
    if (own) personal += drive.entries.getValue("personal")
    return Netdrive(name.orEmpty(), lowerCaseHost(url.orEmpty()), own)
}

private fun lowerCaseHost(url: String): String {
    val start = url.indexOf("://")
    if (start < 0) return url
    val end = url.indexOf('/', start + 3).let { if (it < 0) url.length else it }
    return url.substring(0, start + 3) + url.substring(start + 3, end).lowercase() + url.substring(end)
}

private fun checkDriveUrl(c: Checker, node: Node, url: String) {
    val shown = echo(redactAddress(url))
    fun bad(en: String, de: String) = c.add(node, VALUE, "\"$shown\"$en", "\"$shown\"$de")

    if (url.any(::isPythonSpace)) {
        return bad(" contains a space (write it as %20).", " enthält ein Leerzeichen (als %20 schreiben).")
    }
    if (url.replace("{user}", "").any { it == '{' || it == '}' }) {
        return bad(
            ": only the placeholder {user} is allowed.", ": nur der Platzhalter {user} ist erlaubt.",
        )
    }
    val address = Address.split(url.replace("{user}", "user"))
    when {
        address == null || address.scheme !in setOf("smb", "dav", "davs") || address.host == null -> bad(
            " is not an smb://, dav:// or davs:// address with a server.",
            " ist keine smb://-, dav://- oder davs://-Adresse mit Server.",
        )
        '@' in address.authority -> bad(
            " contains a user name (use {user} in the path).",
            " enthält einen Benutzernamen ({user} im Pfad verwenden).",
        )
        address.query.isNotEmpty() || address.fragment.isNotEmpty() ->
            bad(" must not contain ? or #.", " darf kein ? und kein # enthalten.")
        !address.portOk -> bad(": the port is not a number.", ": der Port ist keine Zahl.")
    }
}

internal fun checkDesktop(c: Checker, root: Node.Obj): DesktopConfig {
    c.keys(root, listOf("version", "bookmarks", "wallpaper", "pointer", "layout", "appearance", "daily_restart", "keep_files", "account_name"))
    val bookmarks = c.list(root, "bookmarks")?.items.orEmpty().mapIndexedNotNull { index, item ->
        val mark = c.asObject(index.toString(), item) ?: return@mapIndexedNotNull null
        c.keys(mark, listOf("title", "url"), required = listOf("title", "url"))
        val title = c.text(mark, "title")
        val url = c.text(mark, "url")
        if (url != null && !isWebAddress(url)) {
            val shown = echo(redactAddress(url))
            c.addAt(
                mark, "url", VALUE,
                "\"$shown\" is not an http:// or https:// address.",
                "\"$shown\" ist keine http://- oder https://-Adresse.",
            )
        }
        Bookmark(title.orEmpty(), url.orEmpty())
    }
    val wallpaper = c.text(root, "wallpaper")
    if (wallpaper != null && ('/' in wallpaper || '\\' in wallpaper || wallpaper.startsWith("."))) {
        c.addAt(
            root, "wallpaper", VALUE,
            "\"wallpaper\" is the file name of a picture next to desktop.json, without a folder.",
            "\"wallpaper\" ist der Dateiname eines Bildes neben desktop.json, ohne Ordner.",
        )
    }
    val pointer = c.obj(root, "pointer")?.let { node ->
        c.keys(node, listOf("touchpad_speed", "mouse_speed"))
        val speeds = listOf("touchpad_speed", "mouse_speed").map { key ->
            c.number(node, key)?.also {
                if (!(it >= -1 && it <= 1)) {
                    c.addAt(
                        node, key, VALUE,
                        "\"$key\" is a number from -1.0 to 1.0.", "\"$key\" ist eine Zahl von -1.0 bis 1.0.",
                    )
                }
            }
        }
        Pointer(speeds[0], speeds[1])
    }
    val layout = when (c.oneOfTwo(root, "layout", "taskbar", "dock")) {
        "taskbar" -> DesktopLayout.TASKBAR
        "dock" -> DesktopLayout.DOCK
        else -> null
    }
    // The next three are for Goldfish OS only.
    c.oneOfTwo(root, "daily_restart", "on", "off")
    checkKeepFiles(c, root, listOf("on", "off"))
    val account = c.text(root, "account_name")
    if (account != null && (length(account) > 40 || account != account.pyStrip() || account.any { it in ":,&" || it.isISOControl() })) {
        c.addAt(
            root, "account_name", VALUE,
            "\"account_name\" is a name of 1 to 40 characters without : , & and without spaces at the start or end.",
            "\"account_name\" ist ein Name aus 1 bis 40 Zeichen ohne : , & und ohne Leerzeichen am Anfang oder Ende.",
        )
    }
    return DesktopConfig(bookmarks, wallpaper, pointer, layout, checkAppearance(c, root))
}

internal fun isWebAddress(url: String): Boolean {
    val rest = when {
        url.startsWith("https://") -> url.substring(8)
        url.startsWith("http://") -> url.substring(7)
        else -> return false
    }
    return rest.isNotEmpty() && rest.none(::isPythonSpace)
}

private fun checkAppearance(c: Checker, root: Node.Obj): Appearance? {
    val look = c.obj(root, "appearance") ?: return null
    c.keys(look, listOf("style", "accent", "wallpaper"))
    val style = when (c.oneOfTwo(look, "style", "light", "dark")) {
        "light" -> Style.LIGHT
        "dark" -> Style.DARK
        else -> null
    }
    val accentText = c.text(look, "accent")
    val accent = Accent.entries.firstOrNull { it.name.lowercase() == accentText }
    if (accentText != null && accent == null) {
        val list = Accent.entries.joinToString(", ") { it.name.lowercase() }
        c.addAt(
            look, "accent", VALUE,
            "\"accent\" is one of $list, not \"${echo(accentText)}\".",
            "\"accent\" ist eine von $list, nicht \"${echo(accentText)}\".",
        )
    }
    val picture = c.text(look, "wallpaper")
    if (picture != null && !WALLPAPER_ID.matches(picture)) {
        c.addAt(
            look, "wallpaper", VALUE,
            "\"wallpaper\" is the name of a picture of the selection (for example \"beach\"), " +
                "not \"${echo(picture)}\".",
            "\"wallpaper\" ist der Name eines Bildes der Auswahl (zum Beispiel \"beach\"), " +
                "nicht \"${echo(picture)}\".",
        )
    }
    return Appearance(style, accent, picture)
}

internal fun checkServer(c: Checker, root: Node.Obj): ServerConfig {
    c.keys(root, listOf("version", "key", "server"), required = listOf("key"))
    val key = c.text(root, "key")?.pyStrip()
    if (key == EXAMPLE_SCHOOL_KEY) {
        c.addAt(
            root, "key", EXAMPLE,
            "\"key\" is still the example value. Generate the school's pairing key with the configuration " +
                "editor (\"Generate key\").",
            "\"key\" ist noch der Beispielwert. Den Verbindungsschlüssel der Schule mit dem " +
                "Konfigurationseditor erzeugen (\"Schlüssel erzeugen\").",
        )
    } else if (key != null && !PAIRING_KEY.matches(key)) {
        c.addAt(
            root, "key", KEY_FORMAT,
            "\"key\" is the school's pairing key: 32 random bytes in base64 (44 characters), from the " +
                "configuration editor or \"openssl rand -base64 32\".",
            "\"key\" ist der Verbindungsschlüssel der Schule: 32 Zufallsbytes in Base64 (44 Zeichen), aus " +
                "dem Konfigurationseditor oder von \"openssl rand -base64 32\".",
        )
    }
    val server = c.text(root, "server")?.pyStrip()?.lowercase()
    if (server != null && !SERVER_NAME.matches(server)) {
        c.addAt(
            root, "server", VALUE,
            "\"server\" is the device name of the school server, for example r12-01.",
            "\"server\" ist der Gerätename des Schulservers, zum Beispiel r12-01.",
        )
    }
    return ServerConfig(key.orEmpty(), server)
}
