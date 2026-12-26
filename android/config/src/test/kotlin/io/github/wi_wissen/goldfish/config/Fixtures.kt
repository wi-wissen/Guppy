// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import java.io.File

/** shared/config-fixtures, which the web installer is tested against too. */
internal object Fixtures {
    val root = File(requireNotNull(System.getProperty("guppy.fixtures")))

    class FileCase(val path: String, val name: String, val problems: List<Problem>)
    class PackageCase(val dir: String, val files: Map<String, String>, val wallpaper: String?, val problems: List<Problem>)

    private val expectations =
        JsonParser.parse("expectations.json", root.resolve("expectations.json").readBytes()) as Node.Obj

    val files = expectations.items("files").map {
        FileCase(it.text("file"), it.text("as"), it.problems(it.text("as")))
            .also { case -> check(it.ok() == case.problems.isEmpty()) { "${case.path}: ok" } }
    }
    val packages = expectations.items("packages").map {
        val names = (it.entries.getValue("files") as Node.Obj).entries.mapValues { (_, file) -> (file as Node.Str).value }
        PackageCase(it.text("dir"), names, (it.entries["wallpaper"] as? Node.Str)?.value, it.problems(null))
            .also { case -> check(it.ok() == case.problems.isEmpty()) { "${case.dir}: ok" } }
    }

    fun bytes(path: String): ByteArray = root.resolve(path).readBytes()

    private fun Node.Obj.items(key: String) = (entries.getValue(key) as Node.Arr).items.map { it as Node.Obj }
    private fun Node.Obj.text(key: String) = (entries.getValue(key) as Node.Str).value
    private fun Node.Obj.ok() = (entries.getValue("ok") as Node.Bool).value
    private fun Node.Obj.problems(file: String?) = items("problems").map { problem ->
        Problem(
            file ?: problem.text("file"),
            (problem.entries.getValue("line") as Node.Num).value.toInt(),
            ProblemCode.entries.single { it.id == problem.text("code") },
            problem.text("en"),
            problem.text("de"),
        )
    }
}
