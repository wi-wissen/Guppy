// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.server

import kotlinx.serialization.json.JsonObject
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files

/** The original server of goldfish-os (src/test/python/school_server.py) on port 47110 of [address]. */
internal class SchoolServerProcess(
    val address: String = "127.0.0.1",
    pairingKey: String? = null,
    schoolKey: File? = null,
    val name: String = "r12-01",
    val directory: File = Files.createTempDirectory("guppy-server").toFile(),
    /** Also a cache for the apps of the tablets; [publish] fills its internet. */
    cache: Boolean = false,
) : AutoCloseable {
    private val process = ProcessBuilder(
        System.getenv("GUPPY_PYTHON") ?: "python3", File("src/test/python/school_server.py").absolutePath,
        requireNotNull(goldfish).path, directory.path, address, pairingKey.orEmpty(), schoolKey?.path.orEmpty(), name,
    ).apply { if (cache) environment()["GUPPY_CACHE"] = "files" }.redirectError(File(directory, "server.log")).start()

    private val answers = process.inputStream.bufferedReader()
    private val ready: JsonObject = requireNotNull(answers.readLine()?.let { parseObject(it.toByteArray()) }) {
        File(directory, "server.log").readText()
    }

    init {
        // It took long to answer: where it hung, for the log of the build server.
        if ("Timeout (" in log) System.err.println("slow start of the school server:\n$log")
    }

    val fingerprint = requireNotNull(ready.text("fingerprint"))
    val code = requireNotNull(ready.text("code"))
    val adminPassword = requireNotNull(ready.text("admin_password"))
    val mainPassword = requireNotNull(ready.text("main_password"))
    val log: String get() = File(directory, "server.log").readText()
    val found = FoundServer(name, listOf(address), setOf("server"))

    fun person(first: String): Pair<String, CharArray> {
        val person = (ready["people"] as JsonObject)[first] as JsonObject
        return requireNotNull(person.text("username")) to requireNotNull(person.text("password")).toCharArray()
    }

    /** A setting of the server, as "Geräte-Einrichtung" there writes it. */
    fun config(file: String, text: String) = File(directory, "config/$file").writeText(text)
    fun state(file: String, text: String) = File(directory, "state/$file").writeText(text)

    /** What the cache finds at [url]. */
    fun publish(url: String, content: ByteArray) = File(directory, "web").run {
        mkdirs()
        resolve(sha256(url.toByteArray())).writeBytes(content)
    }

    /** What the cache has asked the internet for. */
    val asked: List<String> get() = File(directory, "asked").takeIf(File::exists)?.readLines().orEmpty()

    /** A request of the page "Tablets" of the app "Schulserver". */
    fun page(request: JsonObject): JsonObject {
        process.outputStream.apply { write(request.bytes() + '\n'.code.toByte()) }.flush()
        return requireNotNull(parseObject(answers.readLine().toByteArray()))
    }

    override fun close() {
        process.outputStream.close()
        process.waitFor()
    }

    companion object {
        private val goldfish = System.getenv("GOLDFISH_OS")?.takeIf(String::isNotEmpty)?.let { File(it).absoluteFile }

        fun assumeAvailable() {
            check(goldfish != null || System.getenv("GUPPY_INTEROP") != "required") { "GOLDFISH_OS is missing" }
            assumeTrue("no goldfish-os", goldfish != null)
        }

        fun schoolKey(directory: File): File = File(directory, "school").also {
            check(ProcessBuilder("ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-C", "test", "-f", it.path).start().waitFor() == 0)
        }
    }
}
