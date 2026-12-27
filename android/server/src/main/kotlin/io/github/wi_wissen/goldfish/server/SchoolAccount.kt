// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.server

import io.github.wi_wissen.goldfish.config.Netdrive
import io.github.wi_wissen.goldfish.config.NetdriveService
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.net.URLEncoder
import java.time.DateTimeException
import java.time.Instant
import java.time.OffsetDateTime
import javax.net.SocketFactory

public enum class Role { PUPIL, TEACHER, OTHER }

public data class Person(val username: String, val displayName: String, val role: Role)

public sealed interface SignIn {
    public class Active(public val session: SchoolSession) : SignIn

    /** Signed in with a first password, which is used up now: the person must set an own one. */
    public class PasswordDue(public val session: SchoolSession) : SignIn

    /** Wrong name or password. */
    public data object Wrong : SignIn

    /** Too many wrong attempts for this name on this tablet. */
    public data class Locked(val seconds: Int) : SignIn
}

public sealed interface PasswordChange {
    public data object Changed : PasswordChange

    /** [message]: the server's reason, in German. */
    public data class Weak(val message: String) : PasswordChange
    public data object Wrong : PasswordChange
    public data class Locked(val seconds: Int) : PasswordChange
}

/** OpenSSH user certificate: teacher permission for the classroom until midnight. */
public class TeacherCertificate internal constructor(
    /** "ssh-ed25519-cert-v01@openssh.com AAAA…" */
    public val text: String,
    public val validUntil: Instant,
)

/** A pupil in the teacher's list. */
public data class Pupil(val id: String, val displayName: String, val username: String, val groups: List<String>)

public data class NewPassword(val displayName: String, val password: String, val expires: String)

/** Sign-in of persons at the paired school server. */
public class SchoolAccount(private val pairing: Pairing, private val sockets: SocketFactory = SocketFactory.getDefault()) {
    /** One attempt. Overwrites [password]. */
    public fun signIn(username: String, password: CharArray): SignIn {
        try {
            val answer = Channel(pairing.address, pairing.fingerprint, pairing.token, sockets = sockets)
                .post("/v1/account/signin", jsonOf("username" to username.trim().take(100), "password" to String(password)))
            return when (answer.status) {
                200 -> {
                    val session = SchoolSession(pairing, sockets, answer.json)
                    if (answer.json.text("state") == "change") SignIn.PasswordDue(session) else SignIn.Active(session)
                }
                403 -> SignIn.Wrong
                423 -> SignIn.Locked(answer.seconds())
                // The token of this tablet, not the person's.
                401 -> throw ServerException(ServerProblem.NOT_PAIRED)
                404 -> throw ServerException(ServerProblem.NO_SERVER)
                else -> throw ServerException(ServerProblem.BAD_ANSWER, "HTTP ${answer.status}")
            }
        } finally {
            password.fill('\u0000')
        }
    }
}

private fun Answer.seconds(): Int = ((json["seconds"] as? JsonPrimitive)?.intOrNull ?: 300).coerceIn(1, 3600)

/** A signed-in person. In memory only; ends at midnight at the latest. */
public class SchoolSession internal constructor(private val pairing: Pairing, private val sockets: SocketFactory, signedIn: JsonObject) {
    private val token = signedIn.text("session") ?: throw ServerException(ServerProblem.BAD_ANSWER, "no session")

    public val person: Person = Person(
        shown(signedIn.text("username")), shown(signedIn.text("display_name")),
        when (signedIn.text("role")) {
            "teacher" -> Role.TEACHER
            "pupil" -> Role.PUPIL
            else -> Role.OTHER
        },
    )

    private fun call(path: String, vararg fields: Pair<String, Any?>): Answer {
        val answer = Channel(pairing.address, pairing.fingerprint, pairing.token, sockets = sockets).post(path, jsonOf("session" to token, *fields))
        if (answer.status == 401) throw ServerException(ServerProblem.SIGNED_OUT)
        return answer
    }

    private fun Answer.ok(): Answer = when (status) {
        200 -> this
        403 -> throw ServerException(ServerProblem.DENIED)
        404 -> throw ServerException(ServerProblem.BAD_ANSWER, "not found")
        else -> throw ServerException(ServerProblem.BAD_ANSWER, "HTTP $status")
    }

    /** The folders of the person as SMB drives of the server; sign in to them with the same name and password. */
    public fun drives(): NetdriveService {
        val host = if (':' in pairing.address) "[${pairing.address.removeSurrounding("[", "]")}]" else pairing.address
        return NetdriveService(
            "Schulserver", null,
            call("/v1/account/drives").ok().json.objects("drives").mapNotNull { drive ->
                val share = drive.text("share")?.takeIf(::isShare) ?: return@mapNotNull null
                val name = shown(drive.text("name"), 60).ifEmpty { share }.replace("{", "(").replace("}", ")")
                Netdrive(name, "smb://$host/" + URLEncoder.encode(share, "UTF-8").replace("+", "%20"), share == person.username)
            },
        )
    }

    private fun isShare(name: String) = name.isNotBlank() && name.length <= 80 && name != "." && name != ".." &&
        name.none { it in "/\\{}" || it.isISOControl() }

    /** After [SignIn.PasswordDue]. Overwrites [new]. */
    public fun setPassword(new: CharArray): PasswordChange = password(new, null)

    /** Overwrites both. */
    public fun changePassword(old: CharArray, new: CharArray): PasswordChange = password(new, old)

    private fun password(new: CharArray, old: CharArray?): PasswordChange {
        try {
            val answer = call("/v1/account/password", "new_password" to String(new), "old_password" to old?.let(::String))
            return when (answer.status) {
                400 -> PasswordChange.Weak(shown(answer.json.text("message"), 300))
                403 -> PasswordChange.Wrong
                423 -> PasswordChange.Locked(answer.seconds())
                else -> {
                    answer.ok()
                    PasswordChange.Changed
                }
            }
        } finally {
            new.fill('\u0000')
            old?.fill('\u0000')
        }
    }

    /**
     * The permission to use the classroom, for the throw-away key [publicKeyLine] ("ssh-ed25519 AAAA…").
     * Null: this person is no teacher, or the server has no school key.
     */
    public fun teacherCertificate(publicKeyLine: String): TeacherCertificate? {
        if (person.role != Role.TEACHER) return null
        val answer = call("/v1/classroom/certificate", "public_key" to publicKeyLine)
        if (answer.status == 403 || answer.status == 404) return null
        val json = answer.ok().json
        val text = json.text("certificate")?.takeIf(CERTIFICATE::matches) ?: throw ServerException(ServerProblem.BAD_ANSWER, "certificate")
        return try {
            TeacherCertificate(text, OffsetDateTime.parse(json.text("valid_before").orEmpty()).toInstant())
        } catch (error: DateTimeException) {
            throw ServerException(ServerProblem.BAD_ANSWER, "certificate", error)
        }
    }

    /** Teachers only. */
    public fun pupils(): List<Pupil> = call("/v1/teacher/pupils").ok().json.objects("pupils").mapNotNull {
        Pupil(it.text("id") ?: return@mapNotNull null, shown(it.text("display_name")), shown(it.text("username")), it.texts("groups").map(::shown))
    }

    /** A new first password for a pupil, to be told to them. Teachers only. */
    public fun resetPassword(pupilId: String): NewPassword = call("/v1/teacher/reset", "account" to pupilId).ok().json.let {
        NewPassword(
            shown(it.text("display_name")), it.text("password") ?: throw ServerException(ServerProblem.BAD_ANSWER, "no password"),
            shown(it.text("expires")),
        )
    }

    /** Never fails: a session the server does not hear about ends at midnight. */
    public fun signOut() {
        try {
            call("/v1/account/signout")
        } catch (_: ServerException) {
            // over or not reachable
        }
    }

    override fun toString(): String = "SchoolSession(<hidden>)"

    private companion object {
        val CERTIFICATE = Regex("ssh-ed25519-cert-v01@openssh\\.com [A-Za-z0-9+/=]{100,4000}")
    }
}
