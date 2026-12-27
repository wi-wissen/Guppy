// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

/** An address of netdrives.json with the user name filled in. */
internal data class DriveAddress(val scheme: String, val host: String, val port: Int?, val folders: List<String>) {
    companion object {
        /**
         * [url] has passed the check of `:config`. Throws SIGN_IN for a user name that would lead out of the
         * folder it stands for.
         */
        fun of(url: String, user: String): DriveAddress {
            val scheme = url.substringBefore("://").lowercase()
            val rest = url.substringAfter("://")
            val authority = rest.substringBefore('/')
            val path = rest.substringAfter('/', "")
            val name = if (authority.startsWith("[")) authority.substringBefore("]") + "]" else authority.substringBefore(':')
            val port = authority.substring(name.length).removePrefix(":").toIntOrNull()
            val folders = path.split('/').filter { it.isNotEmpty() }.map { part ->
                decode(part.replace("{user}", encode(user))).also {
                    if (!DrivePath.isName(it)) {
                        throw DriveException(if ("{user}" in part) DriveProblem.SIGN_IN else DriveProblem.NOT_FOUND, "address")
                    }
                }
            }
            return DriveAddress(scheme, name.removeSurrounding("[", "]").replace("{user}", encode(user)).lowercase(), port, folders)
        }

        private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

        /** Percent-decoding; "+" stays. Throws NOT_FOUND for what is no UTF-8. */
        fun decode(text: String): String {
            val bytes = java.io.ByteArrayOutputStream()
            var at = 0
            while (at < text.length) {
                val value = if (text[at] == '%' && at + 2 < text.length) text.substring(at + 1, at + 3).toIntOrNull(16) else null
                if (value != null && text[at + 1] != '+' && text[at + 1] != '-') {
                    bytes.write(value)
                    at += 3
                } else {
                    val end = if (text[at].isHighSurrogate() && at + 1 < text.length) at + 2 else at + 1
                    bytes.write(text.substring(at, end).toByteArray())
                    at = end
                }
            }
            return try {
                Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
            } catch (error: CharacterCodingException) {
                throw DriveException(DriveProblem.NOT_FOUND, "address", error)
            }
        }
    }
}

/**
 * The name of a drive as people see it: `{user}` is the user name, cleaned of everything that does not
 * belong into a name. As drive_name of Goldfish OS.
 */
public fun driveName(name: String, user: String, fallback: String): String {
    if ("{user}" !in name) return name
    fun clean(text: String): String {
        val plain = text.map { if (it == '/' || it == '\\' || !it.isPrintable()) ' ' else it }.joinToString("")
        return plain.split(' ').filter { it.isNotEmpty() }.joinToString(" ").take(64).trim()
    }
    return clean(name.replace("{user}", user)).ifEmpty { clean(name.replace("{user}", "")) }.ifEmpty { fallback }
}

private fun Char.isPrintable(): Boolean = when (category) {
    CharCategory.CONTROL, CharCategory.FORMAT, CharCategory.UNASSIGNED, CharCategory.PRIVATE_USE,
    CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR, CharCategory.SPACE_SEPARATOR,
    -> this == ' '
    else -> true
}
