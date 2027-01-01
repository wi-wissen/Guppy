package io.github.wi_wissen.goldfish.store

import io.github.wi_wissen.goldfish.config.ClassroomConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.ConfigResult
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.config.Problem
import io.github.wi_wissen.goldfish.config.ProblemCode
import io.github.wi_wissen.goldfish.webapp.StartPages
import org.json.JSONArray
import org.json.JSONObject

/**
 * Changes from "Geräte-Einrichtung". They go through the same checks as a file from the installer;
 * keys this app does not know about stay as they are. An empty list means: stored.
 */
class ConfigEditor(private val store: ConfigStore) {
    fun setDevice(room: String, number: String, teacher: Boolean): List<Problem> = change(ConfigFile.DEVICE) {
        put("room", room.trim())
        put("number", number.trim())
        if (teacher) put("role", "teacher") else remove("role")
    }

    /** A null [password] keeps the stored one; an empty one is an open network. */
    fun setWifi(ssid: String, password: String?, hidden: Boolean): List<Problem> = change(ConfigFile.NETWORK) {
        val old = optJSONObject("wifi")
        val wifi = JSONObject().put("ssid", ssid)
        if (password == null) {
            old?.opt("password")?.let { wifi.put("password", it) }
        } else if (password.isEmpty()) {
            wifi.put("password", "")
        } else {
            wifi.put("password", password)
        }
        if (hidden) wifi.put("hidden", true)
        put("wifi", wifi)
    }

    /** [entries]: packages of apps and addresses of websites. */
    fun setKiosk(enabled: Boolean, entries: List<String>): List<Problem> = change(ConfigFile.ANDROID) {
        val (addresses, packages) = entries.partition(StartPages::isAddress)
        val kiosk = JSONObject().put("enabled", enabled).put("packages", JSONArray(packages))
        if (addresses.isNotEmpty()) kiosk.put("web_apps", JSONArray(addresses))
        put("kiosk", kiosk)
    }

    /**
     * The key of the setup once more, for a tablet that has given its own away. With another key than the one the school
     * server hands out, this tablet would belong to nobody.
     */
    fun setSchoolKey(content: ByteArray): List<Problem> {
        val result = GoldfishConfig.parseForSetup(ConfigFile.CLASSROOM, content)
        if (result is ConfigResult.Invalid) return result.problems
        val sent = (result.getOrNull() as ClassroomConfig)
        val held = store.model(ConfigFile.CLASSROOM) as? ClassroomConfig
        if (held != null && held.publicKey != sent.publicKey) {
            return listOf(
                Problem(
                    ConfigFile.CLASSROOM.fileName, 0, ProblemCode.VALUE,
                    "this is not the key of your school.", "das ist nicht der Schlüssel deiner Schule.",
                ),
            )
        }
        store.put(ConfigFile.CLASSROOM, ClassroomConfig(sent.publicKey, sent.privateKey, held?.lockedKey).toBytes())
        return emptyList()
    }

    private fun change(file: ConfigFile, edit: JSONObject.() -> Unit): List<Problem> {
        val root = store.raw(file)?.let { JSONObject(it.decodeToString()) } ?: JSONObject().put("version", 1)
        root.edit()
        val content = root.toString(2).toByteArray()
        val result = GoldfishConfig.parse(file, content)
        if (result is ConfigResult.Invalid) return result.problems
        store.put(file, content)
        return emptyList()
    }
}
