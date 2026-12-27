package io.github.wi_wissen.goldfish.webapp

import org.json.JSONException
import org.json.JSONObject
import java.net.MalformedURLException
import java.net.URL

/** Finds the pictures a website names for itself. The input comes from the web: every part may be missing or odd. */
object IconLinks {
    class Found(val manifest: String?, val icons: List<String>)

    private class Icon(val url: String, val size: Int)

    private val LINK = Regex("<link\\b[^>]{0,2000}>", RegexOption.IGNORE_CASE)
    private val ATTRIBUTE = Regex("([a-zA-Z-]{1,40})\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s\"'>]+)")
    private val SIZE = Regex("(\\d{1,5})[xX]\\d{1,5}")

    /** What the start page names: pictures for the home screen of a phone first, then the small ones of the tab. */
    fun inPage(html: String, address: String): Found {
        var manifest: String? = null
        val touch = mutableListOf<Icon>()
        val small = mutableListOf<Icon>()
        for (link in LINK.findAll(html).take(MAX_LINKS)) {
            val attributes = ATTRIBUTE.findAll(link.value).associate { it.groupValues[1].lowercase() to it.groupValues[2].trim('"', '\'').replace("&amp;", "&") }
            val url = attributes["href"]?.let { resolve(address, it) } ?: continue
            val kinds = attributes["rel"].orEmpty().lowercase().split(' ')
            val size = size(attributes["sizes"].orEmpty())
            when {
                "manifest" in kinds -> manifest = manifest ?: url
                kinds.any { it.startsWith("apple-touch-icon") } -> touch += Icon(url, if (size == 0) 180 else size)
                "icon" in kinds && !isVector(url, attributes["type"]) -> small += Icon(url, size)
            }
        }
        return Found(manifest, best(touch) + best(small))
    }

    fun inManifest(json: String, address: String): List<String> = try {
        val icons = JSONObject(json).optJSONArray("icons")
        best(
            (0 until minOf(icons?.length() ?: 0, MAX_LINKS)).mapNotNull { index ->
                val icon = icons?.optJSONObject(index) ?: return@mapNotNull null
                val url = resolve(address, icon.optString("src")) ?: return@mapNotNull null
                if (isVector(url, icon.optString("type")) || icon.optString("purpose") == "monochrome") null else Icon(url, size(icon.optString("sizes")))
            },
        )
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
