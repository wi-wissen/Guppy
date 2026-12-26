// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

/** The kind of a problem. [id] is the code in shared/config-fixtures/expectations.json. */
public enum class ProblemCode(public val id: String) {
    ENCODING("encoding"),
    EMPTY_FILE("empty_file"),
    SYNTAX("syntax"),
    TOO_LARGE("too_large"),
    TOO_DEEP("too_deep"),
    VERSION("version"),
    UNKNOWN_KEY("unknown_key"),
    MISSING_KEY("missing_key"),
    TYPE("type"),
    EMPTY("empty"),
    VALUE("value"),
    EXAMPLE("example"),
    DUPLICATE("duplicate"),
    KEY_FORMAT("key_format"),
    MISSING_FILE("missing_file"),
    PICTURE("picture"),
    UNKNOWN_FILE("unknown_file"),
    NEEDS_SERVER("needs_server"),

    /** Right for Goldfish OS, but not usable on a tablet. */
    NOT_ALLOWED("not_allowed"),
}

/**
 * One problem of one file. [line] starts at 1; 0 means the file as a whole. The texts never contain a
 * password or a key.
 */
public data class Problem(
    val file: String,
    val line: Int,
    val code: ProblemCode,
    val en: String,
    val de: String,
) {
    /** "network.json, line 3: ..." */
    public fun text(german: Boolean): String {
        val reason = if (german) de else en
        if (line == 0) return "$file: $reason"
        return "$file, ${if (german) "Zeile" else "line"} $line: $reason"
    }
}

/** A checked value, or what is wrong. */
public sealed interface ConfigResult<out T> {
    public data class Ok<out T>(val value: T) : ConfigResult<T>

    /** [problems] is never empty. */
    public data class Invalid(val problems: List<Problem>) : ConfigResult<Nothing>

    public fun getOrNull(): T? = when (this) {
        is Ok -> value
        is Invalid -> null
    }

    public val problemsOrEmpty: List<Problem>
        get() = when (this) {
            is Ok -> emptyList()
            is Invalid -> problems
        }
}
