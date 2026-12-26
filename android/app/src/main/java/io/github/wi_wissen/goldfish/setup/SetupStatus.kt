package io.github.wi_wissen.goldfish.setup

import io.github.wi_wissen.goldfish.config.Problem
import org.json.JSONArray
import org.json.JSONObject

/** The answer to `content read …/status`, see docs/SETUP-PROTOCOL.md. */
object SetupStatus {
    const val PROTOCOL = 1

    fun toJson(
        versionName: String,
        versionCode: Int,
        rights: SetupRights,
        finished: Boolean,
        files: Map<String, List<Problem>>,
    ): String = JSONObject()
        .put("protocol", PROTOCOL)
        .put("version_name", versionName)
        .put("version_code", versionCode)
        .put("device_owner", rights.deviceOwner)
        .put("project_media", rights.projectMedia)
        .put("all_files", rights.allFiles)
        .put("secure_settings", rights.secureSettings)
        .put("finished", finished)
        .put(
            "files",
            JSONObject().apply {
                files.forEach { (name, problems) ->
                    val list = problems.map { JSONObject().put("line", it.line).put("en", it.en).put("de", it.de) }
                    put(name, JSONObject().put("ok", problems.isEmpty()).put("problems", JSONArray(list)))
                }
            },
        )
        .toString()
}
