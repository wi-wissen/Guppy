package io.github.wi_wissen.goldfish.webapp

import org.json.JSONException
import org.json.JSONObject
import java.net.MalformedURLException
import java.net.URL

/** Finds the pictures a website names for itself. The input comes from the web: every part may be missing or odd. */
object IconLinks {
    class Found(val manifest: String?, val icons: List<String>, val color: Int?)

    private class Icon(val url: String, val size: Int)

    private val LINK = Regex("<link\\b[^>]{0,2000}>", RegexOption.IGNORE_CASE)
    private val ATTRIBUTE = Regex("([a-zA-Z-]{1,40})\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s\"'>]+)")
    private val THEME = Regex("<meta\\b[^>]{0,500}\\bname\\s*=\\s*[\"']?theme-color\\b[^>]{0,500}>", RegexOption.IGNORE_CASE)
    private val HEX = Regex("#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})")
    private val SIZE = Regex("(\\d{1,5})[xX]\\d{1,5}")

    /** What the start page names: pictures for the home screen of a phone first, then the small ones of the tab. */
    fun inPage(html: String, address: String): Found {
        var manifest: String? = null
        val touch = mutableListOf<Icon>()
        val small = mutableListOf<Icon>()
        for (link in LINK.findAll(html).take(MAX_LINKS)) {
            val attributes = attributes(link.value)
            val url = attributes["href"]?.let { resolve(address, it) } ?: continue
            val kinds = attributes["rel"].orEmpty().lowercase().split(' ')
            val size = size(attributes["sizes"].orEmpty())
            when {
                "manifest" in kinds -> manifest = manifest ?: url
                kinds.any { it.startsWith("apple-touch-icon") } -> touch += Icon(url, if (size == 0) 180 else size)
                "icon" in kinds && !isVector(url, attributes["type"]) -> small += Icon(url, size)
            }
        }
        return Found(manifest, best(touch) + best(small), THEME.find(html)?.let { color(attributes(it.value)["content"]) })
    }

    private fun attributes(tag: String) = ATTRIBUTE.findAll(tag).associate {
        it.groupValues[1].lowercase() to it.groupValues[2].trim('"', '\'').replace("&amp;", "&")
    }

    /** "#1b2b4b" or "#fff"; other ways to write a colour are rare here. */
    fun color(text: String?): Int? {
        val digits = HEX.matchEntire(text.orEmpty().trim())?.groupValues?.get(1) ?: return null
        val six = if (digits.length == 3) digits.map { "$it$it" }.joinToString("") else digits
        return 0xFF000000.toInt() or six.toInt(16)
    }

    fun colorInManifest(json: String): Int? = try {
        color(JSONObject(json).optString("theme_color"))
    } catch (_: JSONException) {
        null
    }

    /** First those made to be cut into any shape ("maskable"). */
    fun inManifest(json: String, address: String): List<String> = try {
        val icons = JSONObject(json).optJSONArray("icons")
        val (maskable, others) = (0 until minOf(icons?.length() ?: 0, MAX_LINKS)).mapNotNull { index ->
            val icon = icons?.optJSONObject(index) ?: return@mapNotNull null
            val url = resolve(address, icon.optString("src")) ?: return@mapNotNull null
            val purpose = icon.optString("purpose").lowercase()
            if (isVector(url, icon.optString("type")) || purpose == "monochrome") null else Icon(url, size(icon.optString("sizes"))) to ("maskable" in purpose)
        }.partition { it.second }
        best(maskable.map { it.first }) + best(others.map { it.first })
    } catch (_: JSONException) {
        emptyList()
    }

    /** The smallest that is large enough, then the next larger ones, then the smaller ones. */
    private fun best(icons: List<Icon>): List<String> {
        val (enough, small) = icons.partition { it.size >= IconPicture.SIZE }
        return (enough.sortedBy { it.size } + small.sortedByDescending { it.size }).map { it.url }
    }

    private fun size(text: String) = SIZE.findAll(text).maxOfOrNull { it.groupValues[1].toInt() } ?: 0

    private fun isVector(url: String, type: String?) = type.orEmpty().contains("svg") || url.substringBefore('?').endsWith(".svg", ignoreCase = true)

    private fun resolve(base: String, link: String): String? = try {
        URL(URL(base), link.trim()).takeIf { link.isNotBlank() && (it.protocol == "https" || it.protocol == URL(base).protocol) }?.toString()
            ?.takeIf { SiteRules.hostOf(it) != null }
    } catch (_: MalformedURLException) {
        null
    }

    private const val MAX_LINKS = 50
}
