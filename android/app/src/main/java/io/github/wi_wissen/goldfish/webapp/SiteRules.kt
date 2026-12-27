package io.github.wi_wissen.goldfish.webapp

import io.github.wi_wissen.goldfish.config.WebAddress

/** What happens with an address in a window. */
enum class Verdict {
    OPEN,

    /** Belongs to another website. */
    FOREIGN,

    /** The teacher's web filter stops it. */
    FILTERED,

    /** No web address: another app, a file, or code. */
    NO_PAGE,
}

/**
 * Decides which pages a window opens. Only pages and frames are asked, never pictures, scripts or data: a website
 * loads those from anywhere, and without them it would be broken.
 *
 * [filterBlock] and [filterAllow] are the lists of the web filter as Chrome gets them (ChromePolicy).
 */
class SiteRules(start: String, further: List<String>, private val filterBlock: List<String>, private val filterAllow: List<String>) {
    private val own: List<String> = listOfNotNull(hostOf(start)?.let(::withoutWww)) + further.map(::withoutWww)

    /** A page of its own in the window. */
    fun page(url: String): Verdict {
        if (url == BLANK) return Verdict.OPEN
        // A document the page itself has made. Its address begins with the one of its maker.
        if (url.startsWith("blob:")) return page(url.removePrefix("blob:"))
        val host = hostOf(url) ?: return Verdict.NO_PAGE
        return when {
            own.none { belongs(host, it) } -> Verdict.FOREIGN
            isFiltered(url, host) -> Verdict.FILTERED
            else -> Verdict.OPEN
        }
    }

    /**
     * A frame inside a page. The page may put any frame there, such as a video. But a tap in a frame of another
     * website ([hasGesture]) must not lead further into the web: that is surfing. [from] is the page or frame that asks.
     */
    fun frame(url: String, hasGesture: Boolean, from: String?): Verdict {
        val host = hostOf(url) ?: return if (url.substringBefore(':') in MADE_BY_PAGE) Verdict.OPEN else Verdict.NO_PAGE
        val isOwn = own.any { belongs(host, it) }
        val byPage = from?.let(::hostOf)?.let { asking -> own.any { belongs(asking, it) } } == true
        return when {
            isFiltered(url, host) -> Verdict.FILTERED
            isOwn || byPage || !hasGesture -> Verdict.OPEN
            else -> Verdict.FOREIGN
        }
    }

    /** One of the listed websites, such as the one that asks for a password. */
    fun isOwn(host: String): Boolean = clean(host).let { name -> own.any { belongs(name, it) } }

    private fun isFiltered(url: String, host: String): Boolean =
        filterBlock.any { matches(url, host, it) } && filterAllow.none { matches(url, host, it) }

    /** An entry as Chrome reads it: "*", a website with its subdomains, ".host" for exactly this one, each with a path. */
    private fun matches(url: String, host: String, entry: String): Boolean {
        if (entry == "*") return true
        val name = entry.substringBefore('/')
        val sameHost = if (name.startsWith(".")) host == name.drop(1) else belongs(host, name)
        val path = entry.substring(name.length)
        return sameHost && (path.isEmpty() || pathOf(url).startsWith(path))
    }

    companion object {
        const val BLANK = "about:blank"
        private val MADE_BY_PAGE = setOf("about", "blob", "data")

        /** Null for everything that is no http or https address. */
        fun hostOf(url: String): String? = if ('\\' in url) null else WebAddress.host(url)?.let(::clean)

        private fun clean(host: String) = host.lowercase().trimEnd('.')

        /** "www." is the same website, but "www.de" is not every address in Germany. */
        private fun withoutWww(host: String): String =
            host.removePrefix("www.").let { if ('.' in it) it else host }

        private fun belongs(host: String, site: String) = host == site || host.endsWith(".$site")

        private fun pathOf(url: String): String =
            url.substringAfter("://").let { rest -> rest.substring(rest.indexOfAny(charArrayOf('/', '?', '#')).let { if (it < 0) rest.length else it }) }
    }
}
