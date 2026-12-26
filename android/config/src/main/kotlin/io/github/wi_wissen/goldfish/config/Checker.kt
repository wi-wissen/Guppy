// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

/** A file with more problems than this is not worth a longer list. */
internal const val MAX_PROBLEMS = 100
private const val MAX_ECHO = 100

/** A value from a file as it may appear in a message: one line, not endless. */
internal fun echo(value: String): String {
    val short = if (value.length <= MAX_ECHO) value else value.take(MAX_ECHO).trimEnd { it.isHighSurrogate() } + "…"
    return if (short.any(Char::isISOControl)) short.map { if (it.isISOControl()) ' ' else it }.joinToString("") else short
}

/** Collects the problems of one parsed file. */
internal class Checker(val file: String) {
    val problems = ArrayList<Problem>()

    fun add(line: Int, code: ProblemCode, en: String, de: String) {
        if (problems.size < MAX_PROBLEMS) problems += Problem(file, line, code, en, de)
    }

    fun add(node: Node, code: ProblemCode, en: String, de: String) = add(node.line, code, en, de)

    private fun wrongType(name: String?, node: Node, en: String, de: String) {
        val quoted = name?.let { "\"${echo(it)}\"" }
        add(node, ProblemCode.TYPE, "${quoted ?: "the file"} must be $en.", "${quoted ?: "die Datei"} muss $de sein.")
    }

    /** [node] as an object, or null with a problem. [name] is its key or index, null for the file. */
    fun asObject(name: String?, node: Node): Node.Obj? =
        node as? Node.Obj ?: null.also { wrongType(name, node, "an object { ... }", "ein Objekt { ... }") }

    fun asList(name: String?, node: Node): Node.Arr? =
        node as? Node.Arr ?: null.also { wrongType(name, node, "a list [ ... ]", "eine Liste [ ... ]") }

    fun asText(name: String?, node: Node): String? =
        (node as? Node.Str)?.value
            ?: null.also { wrongType(name, node, "a text in quotation marks", "ein Text in Anführungszeichen") }

    fun obj(parent: Node.Obj, key: String): Node.Obj? = parent.entries[key]?.let { asObject(key, it) }

    fun list(parent: Node.Obj, key: String): Node.Arr? = parent.entries[key]?.let { asList(key, it) }

    fun bool(parent: Node.Obj, key: String): Boolean? {
        val node = parent.entries[key] ?: return null
        if (node is Node.Bool) return node.value
        wrongType(key, node, "true or false", "true oder false")
        return null
    }

    fun number(parent: Node.Obj, key: String): Double? {
        val node = parent.entries[key] ?: return null
        if (node is Node.Num) return node.value
        wrongType(key, node, "a number", "eine Zahl")
        return null
    }

    /** The text of [key]; null if it is missing, no text, or empty where [allowEmpty] is false. */
    fun text(parent: Node.Obj, key: String, allowEmpty: Boolean = false): String? {
        val node = parent.entries[key] ?: return null
        val value = asText(key, node) ?: return null
        if (!allowEmpty && value.all(::isPythonSpace)) {
            add(node, ProblemCode.EMPTY, "\"$key\" is empty.", "\"$key\" ist leer.")
            return null
        }
        return value
    }

    fun keys(node: Node.Obj, allowed: List<String>, required: List<String> = emptyList()) {
        for ((key, value) in node.entries) {
            if (key !in allowed) {
                val list = allowed.joinToString(", ")
                add(
                    value, ProblemCode.UNKNOWN_KEY,
                    "unknown key \"${echo(key)}\" (allowed: $list).",
                    "unbekannter Schlüssel \"${echo(key)}\" (erlaubt: $list).",
                )
            }
        }
        for (key in required) {
            if (key !in node.entries) add(node, ProblemCode.MISSING_KEY, "\"$key\" is missing.", "\"$key\" fehlt.")
        }
    }

    fun version(root: Node.Obj) {
        val node = root.entries["version"]
        if (node == null) {
            add(root, ProblemCode.VERSION, "\"version\": 1 is missing.", "\"version\": 1 fehlt.")
            return
        }
        // Python: 1 == 1.0 == True
        if ((node is Node.Num && node.value == 1.0) || (node is Node.Bool && node.value)) return
        val shown = when (node) {
            is Node.Num -> echo(node.raw)
            is Node.Bool -> "False"
            is Node.Null -> "None"
            is Node.Str -> echo(node.value).let { if ('\'' in it && '"' !in it) "\"$it\"" else "'${it.replace("'", "\\'")}'" }
            is Node.Arr -> "[...]"
            is Node.Obj -> "{...}"
        }
        add(
            node, ProblemCode.VERSION,
            "version $shown is not known to this system (it knows version 1).",
            "Version $shown kennt dieses System nicht (es kennt Version 1).",
        )
    }
}
