package io.github.wi_wissen.goldfish.setup

import android.util.Log
import io.github.wi_wissen.goldfish.config.AdminConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.ConfigResult
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.config.ProblemCode
import io.github.wi_wissen.goldfish.config.Wallpaper
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.LocalState
import io.github.wi_wissen.goldfish.store.PasswordHash
import org.json.JSONArray
import org.json.JSONObject

/** The rights the installer grants with its commands. */
data class SetupRights(
    val deviceOwner: Boolean,
    val projectMedia: Boolean,
    val allFiles: Boolean,
    val secureSettings: Boolean,
)

data class FinishProblem(val code: String, val file: String, val line: Int, val en: String, val de: String)

sealed interface FinishOutcome {
    val resultCode: Int
    fun toJson(): String

    data object Accepted : FinishOutcome {
        override val resultCode = 1
        override fun toJson() = toJson(emptyList())

        /** [missing]: what a person still has to switch on, on the tablet. */
        fun toJson(missing: List<GuidedSwitch>): String = JSONObject().put("ok", true).apply {
            if (missing.isNotEmpty()) put("missing_switches", JSONArray(missing.map { it.id }))
        }.toString()
    }

    data class Refused(val problems: List<FinishProblem>) : FinishOutcome {
        override val resultCode = 2
        override fun toJson(): String = JSONObject()
            .put("ok", false)
            .put(
                "problems",
                JSONArray(
                    problems.map {
                        JSONObject().put("code", it.code).put("file", it.file).put("line", it.line)
                            .put("en", it.en).put("de", it.de)
                    },
                ),
            )
            .toString()
    }

    /** The setup is already finished: the receiver answers as if it were not there. */
    data object Closed : FinishOutcome {
        override val resultCode = 0
        override fun toJson() = ""
    }
}

/** Checks everything and takes the configuration over, or changes nothing. */
class SetupFinisher(
    private val staged: SetupStore,
    private val config: ConfigStore,
    private val state: LocalState,
    private val rights: () -> SetupRights,
    /** The tablet shows its name afterwards. */
    private val showsName: () -> Boolean = { false },
    private val hash: (String) -> String = PasswordHash::create,
) {
    /** [adminHash]: of a QR setup, which brings no password and no admin.json. */
    @Synchronized
    fun finish(adminHash: String? = null): FinishOutcome = attempt {
        check(rightProblems(rights()), staged.files(), staged.wallpaper(), adminHash)
    }

    private fun attempt(work: () -> FinishOutcome): FinishOutcome {
        if (state.finished) return FinishOutcome.Closed
        return try {
            work()
        } catch (e: Exception) {
            Log.e("Guppy", "finish failed: ${e.javaClass.simpleName}")
            FinishOutcome.Refused(
                listOf(
                    FinishProblem(
                        "internal", "", 0,
                        "The tablet could not store the configuration (${e.javaClass.simpleName}). Try again.",
                        "Das Tablet konnte die Konfiguration nicht speichern (${e.javaClass.simpleName}). Bitte erneut versuchen.",
                    ),
                ),
            )
        }
    }

    private fun check(missing: List<FinishProblem>, files: Map<ConfigFile, ByteArray>, wallpaper: Wallpaper?, adminHash: String?): FinishOutcome {
        val problems = missing.toMutableList()
        val accepted = when (val result = GoldfishConfig.parsePackage(files, wallpaper, adminHash)) {
            is ConfigResult.Ok -> result.value
            is ConfigResult.Invalid -> {
                problems += result.problems.map {
                    val code = if (it.code == ProblemCode.MISSING_FILE) "missing_file" else "invalid_file"
                    FinishProblem(code, it.file, it.line, it.en, it.de)
                }
                null
            }
        }
        // The hash of a file is never taken: over USB the password itself has to come.
        val stored = adminHash ?: (accepted?.admin as? AdminConfig.PlainPassword)?.let { hash(it.password) }
        if (accepted != null && stored == null) {
            problems += SetupStore.hashProblem().let { FinishProblem("invalid_file", it.file, it.line, it.en, it.de) }
        }
        if (problems.isNotEmpty() || accepted == null || stored == null) return FinishOutcome.Refused(problems)

        // A picture that desktop.json does not name is not used.
        val picture = staged.wallpaperFile.takeIf { wallpaper != null && accepted.desktop?.wallpaper != null }
        config.replace(files - ConfigFile.ADMIN, picture, stored)
        state.lastResetBoot = -1
        state.resetAttempts = null
        state.policiesPending = true
        state.switchesPending = GuidedSwitches.REQUIRED
        state.nameToShow = showsName()
        state.finished = true
        staged.clear()
        return FinishOutcome.Accepted
    }

    companion object {
        fun rightProblems(rights: SetupRights): List<FinishProblem> = buildList {
            if (!rights.deviceOwner) {
                add(
                    FinishProblem(
                        "not_device_owner", "", 0,
                        "Guppy is not the device owner of this tablet.",
                        "Guppy ist nicht der Gerätemanager (Device Owner) dieses Tablets.",
                    ),
                )
            }
            fun missing(granted: Boolean, name: String) {
                if (!granted) {
                    add(
                        FinishProblem(
                            "missing_right", "", 0,
                            "The right $name is missing.",
                            "Das Recht $name fehlt.",
                        ),
                    )
                }
            }
            missing(rights.projectMedia, "PROJECT_MEDIA")
            missing(rights.allFiles, "MANAGE_EXTERNAL_STORAGE")
            missing(rights.secureSettings, "WRITE_SECURE_SETTINGS")
        }
    }
}
