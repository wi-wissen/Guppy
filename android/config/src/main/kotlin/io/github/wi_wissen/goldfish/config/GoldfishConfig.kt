// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import io.github.wi_wissen.goldfish.config.ConfigResult.Invalid
import io.github.wi_wissen.goldfish.config.ConfigResult.Ok

/** Reads and checks configuration files. The input is untrusted; no function throws because of it. */
public object GoldfishConfig {
    public const val MAX_JSON_BYTES: Int = 256 * 1024
    public const val MAX_WALLPAPER_BYTES: Int = 20 * 1024 * 1024

    private class Parsed(val root: Node?, val result: ConfigResult<ConfigModel>)

    /** Checks one file by its name; other files are not looked at. */
    public fun parse(fileName: String, bytes: ByteArray): ConfigResult<ConfigModel> {
        val file = ConfigFile.of(fileName) ?: return Invalid(
            listOf(
                Problem(
                    echo(fileName), 0, ProblemCode.UNKNOWN_FILE,
                    "a tablet does not take a file of this name.",
                    "eine Datei mit diesem Namen nimmt das Tablet nicht an.",
                ),
            ),
        )
        return parse(file, bytes)
    }

    public fun parse(file: ConfigFile, bytes: ByteArray): ConfigResult<ConfigModel> = read(file, bytes).result

    /** [parse], and what only a setup asks for: both passwords themselves, and the usable school key. */
    public fun parseForSetup(file: ConfigFile, bytes: ByteArray): ConfigResult<ConfigModel> {
        val parsed = read(file, bytes)
        val problems = forSetup(parsed)
        return if (problems.isEmpty()) parsed.result else Invalid(problems)
    }

    private fun forSetup(parsed: Parsed): List<Problem> {
        val root = parsed.root as? Node.Obj ?: return emptyList()
        return when (val model = parsed.result.getOrNull()) {
            is AdminConfig.Hashes -> listOf(hashedPassword(root))
            is AdminConfig.Passwords -> missingPassword(root, model)
            is ClassroomConfig -> if ("school_public_key" in root.entries) listOf(storedKey(root)) else emptyList()
            else -> emptyList()
        }
    }

    /**
     * Checks all files of a tablet together: each file, the required ones, the picture desktop.json names
     * server.json for apps from the school server, both passwords and the usable school key. [admin]: the hashes of a
     * QR setup, which has no admin.json.
     */
    public fun parsePackage(files: Map<ConfigFile, ByteArray>, wallpaper: Wallpaper? = null, admin: AdminConfig.Hashes? = null): ConfigResult<ConfigPackage> {
        val problems = ArrayList<Problem>()
        val models = HashMap<ConfigFile, ConfigModel>()
        for (file in ConfigFile.entries) {
            val bytes = files[file]
            if (bytes == null) {
                if (file == ConfigFile.ADMIN && admin != null) {
                    models[file] = admin
                } else if (file.required) {
                    problems += Problem(
                        file.fileName, 0, ProblemCode.MISSING_FILE, "the file is missing.", "die Datei fehlt.",
                    )
                }
                continue
            }
            val parsed = read(file, bytes)
            problems += parsed.result.problemsOrEmpty
            val model = parsed.result.getOrNull() ?: continue
            models[file] = model
            val root = parsed.root as? Node.Obj ?: continue
            if (model is DesktopConfig && model.wallpaper != null) {
                problems += checkNamedWallpaper(root.entries.getValue("wallpaper").line, model.wallpaper, wallpaper)
            }
            problems += forSetup(parsed)
            if (model is AndroidConfig && ConfigFile.SERVER !in files) problems += checkServerSources(root)
            // With a problem in desktop.json nobody knows its bookmarks, and a school server may bring them later.
            val bookmarksKnown = ConfigFile.DESKTOP in models || ConfigFile.DESKTOP !in files && ConfigFile.SERVER !in files
            if (model is AndroidConfig && bookmarksKnown) {
                problems += checkKioskWebsites(root, model, models[ConfigFile.DESKTOP] as DesktopConfig?)
            }
        }
        if (problems.isNotEmpty()) return Invalid(problems)
        return Ok(
            ConfigPackage(
                device = models.getValue(ConfigFile.DEVICE) as DeviceConfig,
                admin = models.getValue(ConfigFile.ADMIN) as AdminConfig,
                network = models[ConfigFile.NETWORK] as NetworkConfig?,
                classroom = models[ConfigFile.CLASSROOM] as ClassroomConfig?,
                netdrives = models[ConfigFile.NETDRIVES] as NetdrivesConfig?,
                desktop = models[ConfigFile.DESKTOP] as DesktopConfig?,
                server = models[ConfigFile.SERVER] as ServerConfig?,
                android = models[ConfigFile.ANDROID] as AndroidConfig? ?: AndroidConfig(),
            ),
        )
    }

    /** The problems of the picture alone. [name] is the name the texts call it. */
    public fun checkWallpaper(wallpaper: Wallpaper, name: String = "wallpaper"): List<Problem> =
        checkPicture("wallpaper", 0, name, wallpaper)

    private fun read(file: ConfigFile, bytes: ByteArray): Parsed {
        val name = file.fileName
        if (bytes.size > MAX_JSON_BYTES) {
            val problem = Problem(
                name, 0, ProblemCode.TOO_LARGE,
                "the file is larger than 256 KiB.", "die Datei ist größer als 256 KiB.",
            )
            return Parsed(null, Invalid(listOf(problem)))
        }
        val root = try {
            JsonParser.parse(name, bytes)
        } catch (error: ProblemException) {
            return Parsed(null, Invalid(listOf(error.problem)))
        }
        val checker = Checker(name)
        val model = if (file == ConfigFile.NETDRIVES) {
            checkNetdrives(checker, root)
        } else {
            checker.asObject(null, root)?.let { obj ->
                checker.version(obj)
                when (file) {
                    ConfigFile.DEVICE -> checkDevice(checker, obj)
                    ConfigFile.ADMIN -> checkAdmin(checker, obj)
                    ConfigFile.NETWORK -> checkNetwork(checker, obj)
                    ConfigFile.CLASSROOM -> checkClassroom(checker, obj)
                    ConfigFile.DESKTOP -> checkDesktop(checker, obj)
                    ConfigFile.SERVER -> checkServer(checker, obj)
                    ConfigFile.ANDROID -> checkAndroid(checker, obj)
                    ConfigFile.NETDRIVES -> null
                }
            }
        }
        if (checker.problems.isNotEmpty() || model == null) return Parsed(root, Invalid(checker.problems))
        return Parsed(root, Ok(model))
    }

    private fun checkNamedWallpaper(line: Int, name: String, wallpaper: Wallpaper?): List<Problem> {
        if (wallpaper != null) return checkPicture(ConfigFile.DESKTOP.fileName, line, name, wallpaper)
        return listOf(
            Problem(
                ConfigFile.DESKTOP.fileName, line, ProblemCode.MISSING_FILE,
                "the picture \"${echo(name)}\" is not next to desktop.json.",
                "das Bild \"${echo(name)}\" liegt nicht neben desktop.json.",
            ),
        )
    }

    private fun checkPicture(file: String, line: Int, name: String, wallpaper: Wallpaper): List<Problem> {
        val shown = echo(name)
        fun starts(vararg bytes: Int) = wallpaper.head.size >= bytes.size &&
            bytes.indices.all { wallpaper.head[it].toInt() and 0xff == bytes[it] }
        return when {
            wallpaper.sizeBytes > MAX_WALLPAPER_BYTES -> listOf(
                Problem(
                    file, line, ProblemCode.TOO_LARGE,
                    "the picture \"$shown\" is larger than 20 MB.", "das Bild \"$shown\" ist größer als 20 MB.",
                ),
            )
            !starts(0xff, 0xd8, 0xff) && !starts(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a) -> listOf(
                Problem(
                    file, line, ProblemCode.PICTURE,
                    "\"$shown\" is not a JPEG or PNG picture.", "\"$shown\" ist kein JPEG- oder PNG-Bild.",
                ),
            )
            else -> emptyList()
        }
    }

    /** The installer always writes the password itself; a hash comes only from a school server, see [CryptHash]. */
    private fun hashedPassword(root: Node.Obj) = Problem(
        ConfigFile.ADMIN.fileName, root.entries.getValue("password_hash").line, ProblemCode.NOT_ALLOWED,
        "a tablet needs the passwords themselves, not their hashes. It stores only its own hashes of them.",
        "ein Tablet braucht die Passwörter selbst, nicht ihre Hashes. Es speichert davon nur eigene Hashes.",
    )

    /** A tablet without one of the two would have a page nobody can open. */
    private fun missingPassword(root: Node.Obj, model: AdminConfig.Passwords): List<Problem> =
        listOf("password" to model.password, "root_password" to model.mainPassword).filter { it.second == null }.map { (key, _) ->
            Problem(ConfigFile.ADMIN.fileName, root.line, ProblemCode.MISSING_KEY, "\"$key\" is missing.", "\"$key\" fehlt.")
        }

    /** What a school server hands out. Without the private key a new tablet could not make its certificate. */
    private fun storedKey(root: Node.Obj) = Problem(
        ConfigFile.CLASSROOM.fileName, root.entries.getValue("school_public_key").line, ProblemCode.NOT_ALLOWED,
        "a setup needs \"private_key\" alone. This form comes from the school server only.",
        "eine Einrichtung braucht nur \"private_key\". Diese Form kommt nur vom Schulserver.",
    )

    /** The tablet leaves out a website that is no page of the school. Without any other entry the kiosk would be empty. */
    private fun checkKioskWebsites(root: Node.Obj, android: AndroidConfig, desktop: DesktopConfig?): List<Problem> {
        val kiosk = android.kiosk
        if (!kiosk.enabled || kiosk.packages.isNotEmpty() || kiosk.webApps.isEmpty()) return emptyList()
        val known = (desktop?.bookmarks.orEmpty().map { it.url } + android.webApps.map { it.url }).mapTo(HashSet(), WebAddress::key)
        if (kiosk.webApps.any { WebAddress.key(it) in known }) return emptyList()
        return listOf(
            Problem(
                ConfigFile.ANDROID.fileName, (root.entries.getValue("kiosk") as Node.Obj).entries.getValue("web_apps").line, ProblemCode.EMPTY,
                "the kiosk is enabled with websites only, and none of them is a bookmark of the school: nothing could be opened.",
                "der Kiosk ist nur mit Websites eingeschaltet, und keine davon ist ein Lesezeichen der Schule: Nichts ließe sich öffnen.",
            ),
        )
    }

    /** Apps from the school server without server.json. */
    private fun checkServerSources(root: Node.Obj): List<Problem> =
        listOf("apps", "add").flatMap { (root.entries[it] as? Node.Arr)?.items.orEmpty() }
            .mapNotNull { (it as? Node.Obj)?.entries?.get("source") }
            .filter { it is Node.Str && it.value == "server" }
            .take(MAX_PROBLEMS)
            .map {
                Problem(
                    ConfigFile.ANDROID.fileName, it.line, ProblemCode.NEEDS_SERVER,
                    "the source \"server\" needs server.json.", "die Quelle \"server\" braucht server.json.",
                )
            }
}
