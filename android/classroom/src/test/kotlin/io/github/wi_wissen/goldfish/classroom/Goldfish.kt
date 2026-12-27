// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files

/**
 * The original: goldfish-os/classroom and a Python for it. Both come from the environment, GOLDFISH_OS (a checkout,
 * default: beside this repository) and GUPPY_PYTHON (default python3). Without them the interoperability tests are
 * skipped, with GUPPY_INTEROP=required they fail.
 */
internal object Goldfish {
    private val root = File(System.getenv("GOLDFISH_OS") ?: "../../../goldfish-os").absoluteFile
    val classroom = File(root, "classroom")
    val server = File(root, "server")
    val libraries = File(root, "system/usr/lib/goldfish")
    val python: String = System.getenv("GUPPY_PYTHON") ?: "python3"
    private val required = System.getenv("GUPPY_INTEROP") == "required"

    fun need() = need(File(classroom, "goldfish_rfb.py").exists(), "a checkout of goldfish-os at $root")

    fun need(present: Boolean, what: String) {
        if (required) check(present) { "missing: $what" } else assumeTrue("missing: $what", present)
    }

    fun has(program: String): Boolean =
        System.getenv("PATH").split(":").plus("/usr/sbin").any { File(it, program).canExecute() }

    fun script(name: String, vararg arguments: String): ProcessBuilder =
        ProcessBuilder(python, File("src/test/python/$name").absolutePath, classroom.path, *arguments)
            .redirectError(ProcessBuilder.Redirect.INHERIT)

    fun folder(): File = Files.createTempDirectory("guppy-classroom").toFile().also(File::deleteOnExit)
}
