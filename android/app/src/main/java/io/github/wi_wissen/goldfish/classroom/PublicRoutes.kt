package io.github.wi_wissen.goldfish.classroom

/**
 * The internet without the school network: every IPv4 address that is not private. The app block "Internet
 * sperren" leads these routes into nothing; all others stay as they are.
 */
object PublicRoutes {
    data class Route(val address: String, val prefix: Int)

    private val NOT_PUBLIC = listOf(
        "0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12", "192.168.0.0/16",
        "224.0.0.0/3", // multicast (mDNS) and reserved
    ).map { it.substringBefore('/').toNumber() to it.substringAfter('/').toInt() }

    val IPV4: List<Route> = buildList { split(0, 0) }

    /** All global addresses, and the ones that lead to IPv4 (NAT64). Unique local, link-local and multicast addresses lie outside. */
    val IPV6: List<Route> = listOf(Route("2000::", 3), Route("64:ff9b::", 96), Route("64:ff9b:1::", 48))

    private fun MutableList<Route>.split(start: Long, prefix: Int) {
        val size = 1L shl (32 - prefix)
        val inside = NOT_PUBLIC.any { (address, length) -> prefix >= length && start in address until address + (1L shl (32 - length)) }
        if (inside) return
        val touches = NOT_PUBLIC.any { (address, _) -> address in start until start + size }
        if (!touches) {
            add(Route(start.toAddress(), prefix))
        } else {
            split(start, prefix + 1)
            split(start + size / 2, prefix + 1)
        }
    }

    private fun String.toNumber(): Long = split('.').fold(0L) { sum, part -> sum * 256 + part.toInt() }
    private fun Long.toAddress(): String = listOf(24, 16, 8, 0).joinToString(".") { (this shr it and 255).toString() }
}
