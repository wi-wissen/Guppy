package io.github.wi_wissen.goldfish.reset

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class ResetStepId { APPS, WEB_APPS, STORAGE, MEDIA_LIST, SCREEN_LOCK, WALLPAPER, BRIGHTNESS, VOLUME, WIFI, KEYBOARD }

/** [failures] names packages, folders or a short reason, never contents of the configuration. */
data class StepResult(val step: ResetStepId, val failures: List<String> = emptyList()) {
    val ok: Boolean get() = failures.isEmpty()
}

data class ResetReport(val time: Long, val steps: List<StepResult>) {
    val ok: Boolean get() = steps.all(StepResult::ok)

    /** Files or sign-ins of the person before may still be there, so the tablet must not open. */
    val leavesFiles: Boolean get() = steps.any { (it.step == ResetStepId.STORAGE || it.step == ResetStepId.WEB_APPS) && !it.ok }

    /** This process does not get to see the files. */
    val isOutOfReach: Boolean get() = steps.any { it.step == ResetStepId.STORAGE && it.failures == listOf(SharedStorage.NOT_READABLE) }

    fun toJson(): String = JSONObject()
        .put("time", time)
        .put(
            "steps",
            JSONArray(steps.map { JSONObject().put("step", it.step.name).put("failures", JSONArray(it.failures)) }),
        )
        .toString()

    companion object {
        fun parse(text: String): ResetReport? = try {
            val root = JSONObject(text)
            val steps = root.getJSONArray("steps")
            ResetReport(
                root.getLong("time"),
                (0 until steps.length()).map { index ->
                    val step = steps.getJSONObject(index)
                    val failures = step.getJSONArray("failures")
                    StepResult(
                        ResetStepId.valueOf(step.getString("step")),
                        (0 until failures.length()).map(failures::getString),
                    )
                },
            )
        } catch (_: JSONException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
