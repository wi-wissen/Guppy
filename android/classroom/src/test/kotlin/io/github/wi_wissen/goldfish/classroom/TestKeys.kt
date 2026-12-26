// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.SchoolKey
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.Base64

/** School keys, made for one test run and never written into the repository. */
internal object TestKeys {
    /** A new key in OpenSSH's format, as ssh-keygen writes it. */
    fun pem(): String {
        val key = DeviceKey.generate()
        val public = Base64.getDecoder().decode(key.publicKeyLine.split(" ")[1])
        val point = public.copyOfRange(public.size - 32, public.size)
        fun build(block: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { DataOutputStream(it).block() }.toByteArray()
        fun DataOutputStream.string(bytes: ByteArray) { writeInt(bytes.size); write(bytes) }
        val private = build {
            writeInt(4711); writeInt(4711)
            string("ssh-ed25519".toByteArray()); string(point); string(key.seed + point); string("test".toByteArray())
            var pad = 1
            while (size() % 8 != 0) writeByte(pad++)
        }
        val all = build {
            write("openssh-key-v1\u0000".toByteArray())
            string("none".toByteArray()); string("none".toByteArray()); string(ByteArray(0))
            writeInt(1); string(public); string(private)
        }
        return "-----BEGIN OPENSSH PRIVATE KEY-----\n" +
            Base64.getMimeEncoder(70, "\n".toByteArray()).encodeToString(all) + "\n-----END OPENSSH PRIVATE KEY-----\n"
    }

    fun school(pem: String = pem()): SchoolKey = SchoolKey.parse(pem)!!
}
