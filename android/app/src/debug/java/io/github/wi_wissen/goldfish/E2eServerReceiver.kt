package io.github.wi_wissen.goldfish

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.config.AppSet
import io.github.wi_wissen.goldfish.config.ClassroomConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.server.ServerException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/** The school server for android/e2e/school.py: what "Geräte-Einrichtung" does with taps. Not part of any release. */
class E2eServerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val graph = context.graph
        graph.scope.launch {
            val answer = try {
                run(graph, intent)
            } catch (e: ServerException) {
                "problem ${e.problem}"
            } catch (e: Exception) {
                "error ${e.javaClass.name} ${e.message}"
            }
            pending.setResult(1, answer, null)
            pending.finish()
        }
    }

    private suspend fun run(graph: AppGraph, intent: Intent): String {
        fun text(name: String) = intent.getStringExtra(name)!!
        when (text("do")) {
            "code" -> return graph.server.inspect(text("address")).code
            "pair" -> graph.server.pair(graph.server.inspect(text("address")), text("password").toCharArray())
            "run" -> graph.server.run()
            "unpair" -> graph.server.unpair()
            "admin" -> return graph.auth.check(text("password")).toString()
            "unlock" -> return graph.teacher.unlock(text("password")).toString()
            "rename" -> { // the page "Gerät"; it asks the school server afterwards, as "run" does
                check(graph.editor.setDevice(text("room"), text("number"), teacher = intent.getStringExtra("role") == "teacher").isEmpty())
                graph.applySettings()
            }
            "key" -> { // new rules end the connection for a moment, and with it the answer: "key_said" gives it again
                keySaid = if (graph.editor.setSchoolKey(File(text("file")).readBytes()).isEmpty()) "ok" else "refused"
                if (keySaid == "ok") graph.applySettings()
                return keySaid
            }
            "key_said" -> return keySaid
        }
        val school = graph.config.model(ConfigFile.CLASSROOM) as? ClassroomConfig
        val status = graph.server.state.value
        return JSONObject()
            .put("name", status.name)
            .put("code", status.code)
            .put("problem", status.problem)
            .put("keeps_old_password", status.keepsOldPassword)
            .put("channel", graph.server.channel)
            .put("teacher_until", graph.server.teacherPass.value?.certificate?.validUntil?.epochSecond)
            .put("bookmarks", graph.config.settings()?.desktop?.bookmarks?.joinToString { it.title })
            .put("start_screen", (graph.config.model(ConfigFile.ANDROID) as? AndroidConfig)?.let { "${it.home?.dock} ${it.appSets.map(AppSet::name)}" })
            .put("school_key", school?.publicKey?.line)
            .put("private_key", school?.privateKey != null)
            .put("locked_key", school?.lockedKey != null)
            .put("certificate", graph.certificate.current() != null)
            .put("refused", status.certificate)
            .toString()
    }

    private companion object {
        @Volatile
        var keySaid = ""
    }
}
