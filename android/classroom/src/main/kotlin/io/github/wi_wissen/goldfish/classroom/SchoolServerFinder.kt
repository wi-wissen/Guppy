// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.server.FoundServer
import io.github.wi_wissen.goldfish.server.ServerFinder

/**
 * Finds the school server for ServerSync of :server, with the same mDNS as the classroom. Needs a
 * WifiManager.MulticastLock while [find] runs.
 */
public class SchoolServerFinder internal constructor(private val loopback: Boolean) : ServerFinder {
    public constructor() : this(false)

    /** Blocks for [timeoutMillis]: whoever wants to know whether there are two servers has to wait for the second. */
    override fun find(timeoutMillis: Long): List<FoundServer> {
        val servers = LinkedHashMap<String, FoundServer>()
        ServiceFinder(TYPE, { it.length <= 63 }, { service ->
            val name = cleanText(service.text["name"] ?: service.name, 63).lowercase()
            val roles = service.text["roles"].orEmpty().split(",").filter(String::isNotEmpty).toSet()
            synchronized(servers) {
                if (servers.size < MAX_SERVERS || service.name in servers) {
                    servers[service.name] = FoundServer(name, listOf(service.address.hostAddress.orEmpty()), roles)
                }
            }
        }, { gone -> synchronized(servers) { servers.remove(gone) } }, loopback).use { finder ->
            finder.start()
            try {
                Thread.sleep(timeoutMillis)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        return synchronized(servers) { servers.values.toList() }
    }

    private companion object {
        val TYPE = listOf("_goldfish-server", "_tcp", "local")
        const val MAX_SERVERS = 50
    }
}
