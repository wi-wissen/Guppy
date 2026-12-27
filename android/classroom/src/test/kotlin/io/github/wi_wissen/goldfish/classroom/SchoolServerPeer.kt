// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.config.ServerConfig
import java.io.File

/**
 * The original school server as :server tests it (its school_server.py). The port is fixed, so every test takes an
 * address of its own: :server has 127.0.0.1 and 127.0.0.2, and its tests may run at the same time.
 */
internal class SchoolServerPeer(
    val address: String, key: String, private val directory: File = Goldfish.folder(), private val keep: Boolean = false,
) : AutoCloseable {
    val config = GoldfishConfig.parse("server.json", """{"version": 1, "key": "$key", "server": "r12-01"}""".toByteArray()).getOrNull() as ServerConfig
    private val process: Process
    val fingerprint: String

    init {
        Goldfish.need()
        Goldfish.need(Goldfish.has("openssl"), "openssl")
        val log = File(directory, "server.log")
        process = ProcessBuilder(
            Goldfish.python, File("../server/src/test/python/school_server.py").absolutePath, Goldfish.root.path,
            directory.path, address, key, "", "r12-01",
        ).redirectError(log).start()
        val line = process.inputStream.bufferedReader().readLine()
        fingerprint = (Json.parse(checkNotNull(line) { log.readText() }) as Map<*, *>)["fingerprint"] as String
    }

    fun distribute(network: String) {
        File(directory, "config/network.json").writeText(network)
        File(directory, "state/settings.json").writeText("""{"distribute":true}""")
    }

    fun devices(): Any? = Json.parse(File(directory, "state/devices.json").readText())

    override fun close() {
        process.outputStream.close()
        process.waitFor()
        if (!keep) directory.deleteRecursively()
    }
}
