// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import java.security.MessageDigest

/** The value of "home" in android.json, one entry per line. The same layout always gives the same text. */
public fun HomeLayout.toJson(): String {
    fun list(items: List<String>) = items.joinToString(", ", "[", "]")
    fun rows(entries: List<HomeEntry>, indent: String) = entries.joinToString(",\n") {
        indent + when (it) {
            is HomeEntry.Item -> jsonText(it.item)
            is HomeEntry.Folder -> "{ \"folder\": ${jsonText(it.name)}, \"items\": ${list(it.items.map(::jsonText))} }"
        }
    }
    val where = when {
        hasPages -> "\"pages\": [\n" + pages.joinToString(",\n") { "      [\n${rows(it, "        ")}\n      ]" } + "\n    ]"
        pages.isEmpty() -> "\"grid\": []"
        else -> "\"grid\": [\n${rows(grid, "      ")}\n    ]"
    }
    return "{\n    \"dock\": ${list(dock.map(::jsonText))},\n    $where,\n    \"all_apps\": $allApps\n  }"
}

/** Changes only with the content, not with how a file is written. */
public val HomeLayout.fingerprint: String
    get() = MessageDigest.getInstance("SHA-256").digest(toJson().toByteArray()).joinToString("") { "%02x".format(it) }

/**
 * What a tablet hands to the editor of the website (docs/SETUP-PROTOCOL.md, "The arrangement of a tablet"). A null [home]
 * says that nobody has arranged anything by hand.
 */
public data class Arrangement(
    val home: HomeLayout?,
    /** What the tablet calls its apps, by package name. */
    val names: Map<String, String> = emptyMap(),
    /** What stood in the arrangement the admin began with and is not on this tablet. */
    val notInstalled: List<String> = emptyList(),
) {
    /** Names of apps that are not in [home] are left out, and all of them if the file would be too large for the editor. */
    public fun toBytes(): ByteArray {
        val home = home ?: return "{ \"version\": 1 }\n".toByteArray()
        val there = home.items.toSet()
        val said = names.filterKeys { it in there && "://" !in it }.mapValues { (_, name) -> plainName(name) }.filterValues(String::isNotEmpty)
        val missing = notInstalled.filter { it !in there && "://" !in it }.distinct()
        fun file(names: Map<String, String>) = listOfNotNull(
            "\"version\": 1",
            "\"home\": ${home.toJson()}",
            names.entries.joinToString(",\n", "\"names\": {\n", "\n  }") { (app, name) -> "    ${jsonText(app)}: ${jsonText(name)}" }.takeIf { names.isNotEmpty() },
            missing.joinToString(", ", "\"not_installed\": [", "]", transform = ::jsonText).takeIf { missing.isNotEmpty() },
        ).joinToString(",\n", "{\n", "\n}\n") { "  $it" }.toByteArray()
        return file(said).takeIf { it.size <= GoldfishConfig.MAX_JSON_BYTES } ?: file(emptyMap())
    }

    public companion object {
        public const val FILE_NAME: String = "guppy-startseite.json"
        private const val MAX_NAME = 60

        /** An app may call itself anything, also with signs that turn the direction of a text around. */
        private fun plainName(name: String) = name.map { if (it.isISOControl() || it.category == CharCategory.FORMAT) ' ' else it }
            .joinToString("").trim().take(MAX_NAME).trimEnd { it.isWhitespace() || it.isHighSurrogate() }
    }
}

internal fun jsonText(text: String): String = buildString {
    append('"')
    for (char in text) when {
        char == '"' || char == '\\' -> append('\\').append(char)
        // Half a character is no UTF-8, and U+2028 ends a line in some editors.
        char < ' ' || char.isSurrogate() || char == '\u2028' || char == '\u2029' -> append("\\u%04x".format(char.code))
        else -> append(char)
    }
    append('"')
}
