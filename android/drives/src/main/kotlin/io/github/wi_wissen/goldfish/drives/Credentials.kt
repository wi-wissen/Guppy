// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

/** Who signs in. The password stays in memory only, until [close]. */
public class Credentials(public val user: String, public val domain: String, password: CharArray) : AutoCloseable {
    private val secret = password.copyOf()

    @Volatile
    private var closed = false

    /** A copy; the caller overwrites it after use. */
    internal fun password(): CharArray {
        if (closed) throw DriveException(DriveProblem.CLOSED)
        return secret.copyOf()
    }

    internal fun copy(): Credentials = password().let { copy -> Credentials(user, domain, copy).also { copy.fill('\u0000') } }

    override fun close() {
        closed = true
        secret.fill('\u0000')
    }

    override fun toString(): String = "Credentials(<hidden>)"

    public companion object {
        /** What was typed. For SMB, `DOMAIN\name` sets the domain instead of the one of the service. */
        public fun of(typed: String, password: CharArray, serviceDomain: String?, smb: Boolean): Credentials {
            val name = typed.trim()
            val slash = name.indexOf('\\')
            if (smb && slash >= 0) return Credentials(name.substring(slash + 1), name.substring(0, slash), password)
            return Credentials(name, if (smb) serviceDomain.orEmpty() else "", password)
        }
    }
}
