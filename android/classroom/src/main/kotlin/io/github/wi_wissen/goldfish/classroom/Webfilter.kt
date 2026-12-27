// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import java.net.IDN
import java.net.URLDecoder

/**
 * What the block "Webfilter" does, as goldfish_classroom_webfilter.py. The lists hold clean entries only: a
 * domain with all its subdomains, or a domain with a path and everything below it.
 */
public class WebfilterSettings(
    public val mode: Mode,
    /** [Mode.BLOCK]: these lists. */
    categories: Set<Category>,
    /** [Mode.BLOCK]: further websites. */
    block: List<String>,
    /** [Mode.ALLOW]: the only websites. */
    allow: List<String>,
) {
    public enum class Mode(internal val id: String) { BLOCK("block"), ALLOW("allow") }

    public enum class Category(internal val id: String) { AI("ai"), GAMES("games") }

    public val categories: Set<Category> = Category.entries.filterTo(linkedSetOf()) { it in categories }
    public val block: List<String> = clean(block)
    public val allow: List<String> = clean(allow)

    internal fun toMap(): Map<String, Any?> =
        linkedMapOf("mode" to mode.id, "categories" to categories.map { it.id }, "block" to block, "allow" to allow)

    /** To keep them on the teacher tablet. */
    public fun toJson(): String = Json.write(toMap())

    override fun equals(other: Any?): Boolean = other is WebfilterSettings && other.toMap() == toMap()
    override fun hashCode(): Int = toMap().hashCode()
    override fun toString(): String = toJson()

    public companion object {
        private const val MAX_SITES = 200
        private const val MAX_SITE = 300
        private val HOST = Regex("([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z][a-z0-9-]*[a-z0-9]")
        private const val PATH_CHARACTERS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_.-~/%:@!$&'()*+,;="

        public val DEFAULT: WebfilterSettings = WebfilterSettings(
            Mode.BLOCK, Category.entries.toSet(), emptyList(), listOf("wikipedia.org", "klexikon.zum.de", "schulki.de"),
        )

        /** What [toJson] wrote; null if it is not usable. */
        public fun parse(json: String): WebfilterSettings? =
            if (json.length > MAX_HEADER) null else try { read(Json.parse(json)) } catch (_: ProtocolException) { null }

        /** Settings from the network with only what is valid, or null if they are none at all. */
        internal fun read(value: Any?): WebfilterSettings? {
            if (value !is Map<*, *>) return null
            val mode = Mode.entries.firstOrNull { it.id == value["mode"] } ?: return null
            fun listed(key: String) = (value[key] as? List<*>).orEmpty().take(MAX_SITES).filterIsInstance<String>()
            val names = (value["categories"] as? List<*>).orEmpty()
            return WebfilterSettings(mode, Category.entries.filterTo(linkedSetOf()) { it.id in names }, listed("block"), listed("allow"))
        }

        private fun clean(sites: List<String>) = sites.take(MAX_SITES).mapNotNull(::site).distinct()

        /**
         * What a person typed or pasted as an entry of the lists, or null:
         * "https://www.Example.org/a/?b#c" is "example.org/a".
         */
        public fun site(text: String): String? {
            val typed = text.trim()
            if (typed.isEmpty() || typed.length > MAX_SITE || typed.any(Char::isWhitespace)) return null
            val address = if ("://" in typed) typed else "https://$typed"
            val scheme = address.substringBefore("://").lowercase()
            if (scheme != "http" && scheme != "https") return null
            val rest = address.substringAfter("://")
            val end = rest.indexOfFirst { it in "/?#" }.let { if (it < 0) rest.length else it }
            var host = rest.substring(0, end).substringAfterLast('@').substringBefore(':').lowercase().trimEnd('.')
            for (prefix in listOf("*.", "www.")) host = host.removePrefix(prefix)
            host = try { IDN.toASCII(host).lowercase() } catch (_: IllegalArgumentException) { return null }
            if (host.length !in 4..253 || !HOST.matches(host)) return null
            val path = rest.substring(end).substringBefore('#').substringBefore('?').trimEnd('/')
            return host + buildString {
                for (byte in path.toByteArray()) {
                    val char = (byte.toInt() and 0xff).toChar()
                    if (char in PATH_CHARACTERS) append(char) else append('%').append("%02X".format(byte.toInt() and 0xff))
                }
            }
        }

        /** An entry as people write it: umlauts instead of xn--. */
        public fun shown(entry: String): String {
            val host = entry.substringBefore('/')
            val path = entry.substring(host.length)
            val decoded = try { URLDecoder.decode(path.replace("+", "%2B"), "UTF-8") } catch (_: IllegalArgumentException) { path }
            return IDN.toUnicode(host) + decoded
        }
    }
}

/** The websites of the categories, one a line as in https://github.com/wi-wissen/classroom-webfilter. */
public class CategoryLists private constructor(internal val ai: List<String>, internal val games: List<String>) {
    public companion object {
        private const val MAX_ENTRIES = 5000

        /** The copy that comes with the app. */
        public val BUNDLED: CategoryLists by lazy {
            // The whole path: R8 may move the class to another package.
            fun load(name: String) = CategoryLists::class.java.getResourceAsStream("/io/github/wi_wissen/goldfish/classroom/webfilter/$name.txt")!!.use { it.readBytes().decodeToString() }
            CategoryLists(entries(load("ai"))!!, entries(load("games"))!!)
        }

        /** Newer lists; null if one is damaged or suddenly much shorter than the one of the app. */
        public fun parse(ai: String, games: String): CategoryLists? {
            val newAi = entries(ai) ?: return null
            val newGames = entries(games) ?: return null
            return if (newAi.size * 2 < BUNDLED.ai.size || newGames.size * 2 < BUNDLED.games.size) null else CategoryLists(newAi, newGames)
        }

        private fun entries(text: String): List<String>? {
            val lines = text.lineSequence().map(String::trim).filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
            if (lines.size > MAX_ENTRIES) return null
            return lines.map { WebfilterSettings.site(it) ?: return null }.distinct()
        }
    }
}

/**
 * The web filter as Chrome's managed configuration. Chrome takes the two lists at once, also in a running
 * browser; [incognitoModeAvailability] only at its next start, so set that one always, not only with the filter.
 */
public class ChromePolicy private constructor(
    /** URLBlocklist */
    public val urlBlocklist: List<String>,
    /** URLAllowlist */
    public val urlAllowlist: List<String>,
    /**
     * DefaultSearchProviderSearchURL (with DefaultSearchProviderEnabled = true), or null for no change. With the
     * category AI the search engines that answer with AI are blocked; Goldfish OS leads to this one.
     */
    public val searchUrl: String?,
) {
    /** IncognitoModeAvailability: disabled. */
    public val incognitoModeAvailability: Int = 1

    public companion object {
        /** Chrome ignores entries above this number (kMaxUrlFiltersPerPolicy). */
        private const val MAX_FILTERS = 1000

        /** The filter is off. */
        public val OFF: ChromePolicy = ChromePolicy(emptyList(), emptyList(), null)

        public fun of(settings: WebfilterSettings, lists: CategoryLists = CategoryLists.BUNDLED): ChromePolicy {
            if (settings.mode == WebfilterSettings.Mode.ALLOW) {
                return ChromePolicy(listOf("*"), settings.allow.take(MAX_FILTERS), null)
            }
            val ai = WebfilterSettings.Category.AI in settings.categories
            // The teacher's own entries first: nothing pushes them out.
            val block = LinkedHashSet(settings.block)
            if (ai) {
                // A dot in front: exactly this host. noai.duckduckgo.com stays.
                block += listOf(".duckduckgo.com", ".www.duckduckgo.com")
                block += lists.ai
            }
            if (WebfilterSettings.Category.GAMES in settings.categories) block += lists.games
            return ChromePolicy(block.take(MAX_FILTERS), emptyList(), if (ai) "https://noai.duckduckgo.com/?q={searchTerms}" else null)
        }
    }
}
