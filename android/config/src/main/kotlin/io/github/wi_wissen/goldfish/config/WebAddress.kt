// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

/** Addresses of websites as the start screen compares them. */
public object WebAddress {
    /**
     * The same for two ways to write one address: "https://Anton.app:443" and "https://anton.app/". Path, query and
     * fragment count as they are. What is no web address stays as it is.
     */
    public fun key(url: String): String {
        val address = if (isWebAddress(url)) Address.split(url) else null
        if (address?.host == null) return url
        val authority = address.authority.lowercase().removeSuffix(if (address.scheme == "https") ":443" else ":80").removeSuffix(":")
        val rest = url.substringAfter("//").substring(address.authority.length)
        return "${address.scheme}://$authority${if (rest.startsWith("/")) "" else "/"}$rest"
    }

    /** "anton.app" for "https://anton.app/schule", null for what is no web address. */
    public fun host(url: String): String? = if (isWebAddress(url)) Address.split(url)?.host else null
}
