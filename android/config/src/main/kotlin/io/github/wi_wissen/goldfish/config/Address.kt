// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import java.net.InetAddress
import java.net.UnknownHostException
import java.text.Normalizer

/** The parts of an address that the checks need, split like Python's urllib.parse.urlsplit. */
internal class Address private constructor(
    val scheme: String,
    val authority: String,
    val host: String?,
    val portOk: Boolean,
    val query: String,
    val fragment: String,
) {
    companion object {
        /** null for an address with a malformed server part, for example an open [. */
        fun split(text: String): Address? {
            var rest = text.dropWhile { it <= ' ' }.filterNot { it == '\t' || it == '\r' || it == '\n' }
            var scheme = ""
            val colon = rest.indexOf(':')
            if (colon > 0 && isLetter(rest[0]) &&
                rest.substring(0, colon).all { isLetter(it) || it in '0'..'9' || it in "+-." }
            ) {
                scheme = rest.substring(0, colon).lowercase()
                rest = rest.substring(colon + 1)
            }
            var authority = ""
            if (rest.startsWith("//")) {
                val end = rest.indexOfAny(charArrayOf('/', '?', '#'), 2).let { if (it < 0) rest.length else it }
                authority = rest.substring(2, end)
                rest = rest.substring(end)
            }
            val normalized = Normalizer.normalize(authority.filterNot { it in "@:#?" }, Normalizer.Form.NFKC)
            if (authority.any { it.code > 127 } && normalized.any { it in "/?#@:" }) return null
            val fragment = rest.substringAfter('#', "")
            val query = rest.substringBefore('#').substringAfter('?', "")

            val server = authority.substringAfterLast('@')
            val host: String
            val afterHost: String
            if ('[' in authority || ']' in authority) {
                if (!server.startsWith("[") || ']' !in server) return null
                host = server.substring(1).substringBefore(']')
                afterHost = server.substringAfter(']')
                if (!isIpv6(host) || (afterHost.isNotEmpty() && !afterHost.startsWith(":"))) return null
            } else {
                host = server.substringBefore(':')
                afterHost = server.substring(host.length)
            }
            val port = afterHost.removePrefix(":")
            val portOk = port.isEmpty() ||
                (port.all { it in '0'..'9' } && (port.trimStart('0').ifEmpty { "0" }.toIntOrNull() ?: 65536) <= 65535)
            return Address(scheme, authority, host.lowercase().ifEmpty { null }, portOk, query, fragment)
        }

        private fun isLetter(char: Char) = char in 'a'..'z' || char in 'A'..'Z'

        private fun isIpv6(host: String): Boolean {
            if (':' !in host || !host.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }) {
                return false
            }
            return try {
                InetAddress.getByName(host) // a literal: no lookup
                true
            } catch (_: UnknownHostException) {
                false
            }
        }
    }
}

/** [address] for a message: without a user name or password and without the query. */
internal fun redactAddress(address: String): String {
    var text = address
    val user = text.lastIndexOf('@')
    if (user >= 0) {
        val start = text.indexOf("://").let { if (it in 0 until user) it + 3 else 0 }
        text = text.substring(0, start) + "…" + text.substring(user)
    }
    val query = text.indexOfFirst { it == '?' || it == '#' }
    if (query >= 0 && query < text.length - 1) text = text.substring(0, query + 1) + "…"
    return text
}
