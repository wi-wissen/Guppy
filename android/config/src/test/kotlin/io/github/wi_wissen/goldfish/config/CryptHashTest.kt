// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.Base64

class CryptHashTest {
    private val passwords = listOf("geheim", "", "Grüße €😀 mit Leerzeichen", "x".repeat(63), "x".repeat(64), "x".repeat(65), "x".repeat(200))

    /** From the publications: Drepper's SHA-crypt, and one hash of libxcrypt so that yescrypt is tested everywhere. */
    @Test
    fun `known hashes`() {
        assertTrue(CryptHash.verify("Hello world!", "$6\$saltstring\$svn8UoSVapNtMuq1ukKS4tPQd8iKwSMHWjl/O817G3uBnIFNjnQJuesI68u4OTLiBFdcbYEdFCoEOfaS35inz1"))
        assertTrue(CryptHash.verify("Hello world!", "$5\$saltstring$5B8vYYiY.CVt1RlTTf8KbXBH3hsxY/GNooZaBBGWEc5"))
        assertTrue(CryptHash.verify("geheim", YESCRYPT))
        assertFalse(CryptHash.verify("Geheim", YESCRYPT))
    }

    @Test
    fun `the same as the crypt of Linux`() {
        // Python's crypt module (until 3.12) is libxcrypt. One password a line in Base64, hashes in the same order.
        val script = """
            import base64, crypt, sys
            salts = ["${'$'}y${'$'}j9T${'$'}", "${'$'}y${'$'}j75${'$'}", "${'$'}y${'$'}jAT${'$'}", "${'$'}6${'$'}", "${'$'}6${'$'}rounds=1234${'$'}", "${'$'}5${'$'}"]
            for number, line in enumerate(sys.stdin.read().split("\n")[:-1]):
                word = base64.b64decode(line).decode()
                for prefix in salts:
                    print(crypt.crypt(word, prefix + ("abcdefgh%d.F5Jx5fExrKuPp53xLKQ" % number)[:20 if "y" in prefix else 9]))
        """.trimIndent()
        val peer = ProcessBuilder(System.getenv("GUPPY_PYTHON") ?: "python3", "-W", "ignore", "-c", script)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        peer.outputStream.use { out -> passwords.forEach { out.write((Base64.getEncoder().encodeToString(it.toByteArray()) + "\n").toByteArray()) } }
        val hashes = peer.inputStream.bufferedReader().readLines()
        val works = peer.waitFor() == 0
        if (System.getenv("GUPPY_INTEROP") == "required") check(works) { "missing: a Python with the module crypt (GUPPY_PYTHON, at most 3.12)" }
        assumeTrue("no Python with the module crypt", works)
        assertEquals(passwords.size * 6, hashes.size)
        val pairs = hashes.mapIndexed { index, hash -> passwords[index / 6] to hash }
        for ((word, hash) in pairs) {
            assertTrue("$word $hash", CryptHash.verify(word, hash))
            assertFalse("$word $hash", CryptHash.verify(word + "x", hash))
        }
    }

    @Test
    fun `what is damaged or not supported matches nothing`() {
        for (hash in listOf(
            "", "$", "geheim", "!", "*", "$1\$salt\$hash", "$2b\$05\$" + "a".repeat(53), "$7\$C6....$" + "a".repeat(60), "\$gy\$j9T\$abc$" + "a".repeat(43),
            "\$y\$j9T\$abc", "\$y\$j9T\$a$" + "a".repeat(43), "\$y\$zzzzzzzzzz\$abcd$" + "a".repeat(43), "\$y\$jzT\$abcd$" + "a".repeat(43), YESCRYPT.dropLast(1), "$YESCRYPT\n",
            "$6\$rounds=99999999\$salt$" + "a".repeat(86), "$6\$salt$" + "a".repeat(85),
        )) {
            assertFalse(hash, CryptHash.supports(hash) && hash.length < 20)
            assertFalse(hash, CryptHash.verify("geheim", hash))
        }
    }

    private companion object {
        const val YESCRYPT = "\$y\$j9T\$F5Jx5fExrKuPp53xLKQ..1\$iLMagHjBvrahXhlULvb9yW5faxBRfc3sREKM24WCe2C"
    }
}
