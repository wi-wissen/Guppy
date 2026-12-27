// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.server.DeviceIdentity
import io.github.wi_wissen.goldfish.server.FoundServer
import io.github.wi_wissen.goldfish.server.Inventory
import io.github.wi_wissen.goldfish.server.ServerProblem
import io.github.wi_wissen.goldfish.server.ServerState
import io.github.wi_wissen.goldfish.server.ServerSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.util.Base64

/** ServerSync of :server with the original server, announced by Avahi as Goldfish OS does it. */
class SchoolServerFinderTest {
    @get:Rule
    val limit: Timeout = Timeout.seconds(60)

    private val finder = SchoolServerFinder(loopback = true)

    /** Avahi with a host name of its own for [address], since the computer's name belongs to 127.0.0.1. */
    private fun <T> announced(address: String, block: (FoundServer) -> T): T {
        val host = "guppy-${address.substringAfterLast('.')}.local"
        val processes = listOf(
            listOf("avahi-publish", "-a", "-R", host, address),
            listOf("avahi-publish", "-s", "-H", host, "goldfish on r12-01", "_goldfish-server._tcp", "47110", "v=1", "name=r12-01", "roles=server,cache", "room=r12"),
        ).map { ProcessBuilder(it).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() }
        try {
            // As long as ServerSync looks: Avahi leaves out an answer that it has just given to somebody else.
            return block(eventually("the server is announced at $address", 20) { finder.find(4000).firstOrNull { it.addresses == listOf(address) } })
        } finally {
            processes.forEach(Process::destroy)
            processes.forEach(Process::waitFor)
        }
    }

    @Test
    fun `the server is found through Avahi, also at a new address`() {
        Goldfish.need(Goldfish.has("avahi-publish"), "avahi-utils")
        val key = Base64.getEncoder().encodeToString(DeviceKey.generate().seed)
        val folder = Goldfish.folder()
        val sync = ServerSync(DeviceIdentity("tablet1", "r204-07"), finder = finder)
        val inventory = Inventory("r204", "07")

        val paired = SchoolServerPeer("127.0.0.5", key, folder, keep = true).use { server ->
            assertEquals(ServerProblem.NOT_FOUND, sync.run(ServerState.EMPTY, server.config, inventory).problem?.problem)
            announced(server.address) { found ->
                assertEquals("r12-01" to setOf("server", "cache"), found.name to found.roles)
                val result = sync.run(ServerState.EMPTY, server.config, inventory)
                assertNull(result.problem)
                assertEquals(server.fingerprint, result.state.pairing?.fingerprint)
                result.state
            }
        }
        SchoolServerPeer("127.0.0.6", key, folder).use { server ->
            val result = announced(server.address) { sync.run(paired, server.config, inventory) }
            assertNull(result.problem)
            assertEquals("127.0.0.6", result.state.pairing?.address)
        }
    }
}
