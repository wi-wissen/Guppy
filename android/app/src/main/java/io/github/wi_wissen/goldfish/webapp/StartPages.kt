package io.github.wi_wissen.goldfish.webapp

import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.config.Bookmark
import io.github.wi_wissen.goldfish.config.WebAddress

/** A website on the start screen. */
data class StartPage(val url: String, val name: String, val hosts: List<String> = emptyList(), val inBrowser: Boolean = false) {
    val key: String get() = WebAddress.key(url)
}

object StartPages {
    /** The bookmarks of the school in their order, refined by android.json, then what only android.json has. */
    fun of(bookmarks: List<Bookmark>, android: AndroidConfig): List<StartPage> {
        val rules = android.webApps.associateBy { WebAddress.key(it.url) }
        val pages = bookmarks.map { mark ->
            val rule = rules[WebAddress.key(mark.url)]
            // Goldfish OS checks bookmarks less strictly. What has no host opens in the browser, as before.
            val inBrowser = rule?.inBrowser ?: (WebAddress.host(mark.url) == null)
            StartPage(mark.url, rule?.name ?: mark.title, rule?.hosts.orEmpty(), inBrowser)
        }
        val known = pages.mapTo(HashSet()) { it.key }
        return pages + android.webApps.filter { WebAddress.key(it.url) !in known }
            .map { StartPage(it.url, it.name ?: WebAddress.host(it.url) ?: it.url, it.hosts, it.inBrowser) }
    }

    /** The websites among the entries of the kiosk, in its order. */
    fun inKiosk(pages: List<StartPage>, kiosk: Set<String>): List<StartPage> = kiosk.filter(::isAddress).map { url ->
        pages.find { it.key == WebAddress.key(url) } ?: StartPage(url, WebAddress.host(url) ?: url)
    }.filter { !it.inBrowser }

    /** The kiosk names apps by their package and websites by their address. */
    fun isAddress(entry: String): Boolean = "://" in entry
}
