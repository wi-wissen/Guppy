// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FixturesTest {
    private fun lines(problems: List<Problem>) =
        problems.joinToString("\n") { "${it.file}:${it.line} ${it.code.id}\n  ${it.en}\n  ${it.de}" }

    private fun wallpaper(path: String): Wallpaper =
        Fixtures.bytes(path).let { Wallpaper(it.size.toLong(), it.copyOf(8)) }

    /** Every file at once, so that one run shows every difference. */
    private fun report(results: List<Triple<String, String, String>>) = assertEquals(
        results.joinToString("\n") { "== ${it.first}\n${it.second}" },
        results.joinToString("\n") { "== ${it.first}\n${it.third}" },
    )

    @Test
    fun everyFileHasTheExpectedProblems() {
        assertTrue(Fixtures.files.size > 100)
        report(
            Fixtures.files.map { case ->
                val result = GoldfishConfig.parse(case.name, Fixtures.bytes(case.path))
                Triple(case.path, lines(case.problems), lines(result.problemsOrEmpty))
            },
        )
    }

    @Test
    fun everyPackageHasTheExpectedProblems() = report(
        Fixtures.packages.map { case ->
            val files = case.files.entries.associate { (name, file) ->
                requireNotNull(ConfigFile.of(name)) to Fixtures.bytes("${case.dir}/$file")
            }
            val result = GoldfishConfig.parsePackage(files, case.wallpaper?.let { wallpaper("${case.dir}/$it") })
            Triple(case.dir, lines(case.problems), lines(result.problemsOrEmpty))
        },
    )

    @Test
    fun everyFixtureIsListed() {
        val listed = Fixtures.files.map { it.path } +
            Fixtures.packages.flatMap { case -> (case.files.values + listOfNotNull(case.wallpaper)).map { "${case.dir}/$it" } }
        val present = listOf("valid", "invalid", "packages").flatMap { dir ->
            Fixtures.root.resolve(dir).walk().filter { it.isFile }.map { it.relativeTo(Fixtures.root).invariantSeparatorsPath }
        }
        assertEquals(present.sorted(), listed.sorted())
    }

    /** The fixtures use "example-secret" where a message must not repeat a value. */
    @Test
    fun noMessageRepeatsASecret() {
        for (case in Fixtures.files) {
            for (problem in GoldfishConfig.parse(case.name, Fixtures.bytes(case.path)).problemsOrEmpty) {
                assertFalse(case.path, "example-secret" in problem.toString())
            }
        }
    }
}
