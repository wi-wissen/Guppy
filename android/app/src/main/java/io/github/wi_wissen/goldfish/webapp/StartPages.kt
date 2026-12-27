package io.github.wi_wissen.goldfish.webapp

import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.config.Bookmark
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.config.OpenIn
import io.github.wi_wissen.goldfish.config.WebAddress
import io.github.wi_wissen.goldfish.config.WebApp
import io.github.wi_wissen.goldfish.store.DeviceSettings

/** A website on the start screen. */
data class StartPage(val url: String, val name: String, val hosts: List<String> = emptyList(), val inBrowser: Boolean = false) {
    val key: String get() = WebAddress.key(url)
}

object StartPages {
    /** The bookmarks of the school in their order, refined by android.json, then what only android.json has. */
    fun of(bookmarks: List<Bookmark>, android: AndroidConfig, teacher: Boolean): List<StartPage> {
        // Teachers surf freely, so on their tablet a window must be asked for.
        fun inBrowser(rule: WebApp?) = if (teacher) rule?.open != OpenIn.WINDOW else rule?.open == OpenIn.BROWSER
        val rules = android.webApps.associateBy { WebAddress.key(it.url) }
        val pages = bookmarks.map { mark ->
            val rule = rules[WebAddress.key(mark.url)]
            // Goldfish OS checks bookmarks less strictly. What has no host opens in the browser, as before.
            StartPage(mark.url, rule?.name ?: mark.title, rule?.hosts.orEmpty(), inBrowser(rule) || WebAddress.host(mark.url) == null)
        }
        val known = pages.mapTo(HashSet()) { it.key }
        return pages + android.webApps.filter { WebAddress.key(it.url) !in known }
            .map { StartPage(it.url, it.name ?: WebAddress.host(it.url) ?: it.url, it.hosts, inBrowser(it)) }
    }

    fun of(settings: DeviceSettings): List<StartPage> =
        of(settings.desktop?.bookmarks.orEmpty(), settings.android, settings.device.role == DeviceRole.TEACHER)

    /** The websites of the kiosk, in its order. There they always have a window. What the school has no page for is left out. */
    fun inKiosk(pages: List<StartPage>, kiosk: Set<String>): List<StartPage> = kiosk.filter(::isAddress).mapNotNull { url ->
        pages.find { it.key == WebAddress.key(url) }?.copy(inBrowser = false)
    }.distinctBy { it.key }

    /** The kiosk names apps by their package and websites by their address. */
    fun isAddress(entry: String): Boolean = "://" in entry
}
