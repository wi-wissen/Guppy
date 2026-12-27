// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
        // Python's crypt module (until 3.12) is libxcrypt.
        val script = """
            import crypt, json, sys, warnings
            passwords = json.load(sys.stdin)
            salts = ["${'$'}y${'$'}j9T${'$'}", "${'$'}y${'$'}j75${'$'}", "${'$'}y${'$'}jAT${'$'}", "${'$'}6${'$'}", "${'$'}6${'$'}rounds=1234${'$'}", "${'$'}5${'$'}"]
            out = []
            for number, word in enumerate(passwords):
                for prefix in salts:
                    out.append([word, crypt.crypt(word, prefix + ("abcdefgh%d.F5Jx5fExrKuPp53xLKQ" % number)[:20 if "y" in prefix else 9])])
            print(json.dumps(out))
        """.trimIndent()
        val peer = ProcessBuilder(Goldfish.python, "-W", "ignore", "-c", script).start()
        peer.outputStream.use { it.write(Json.write(passwords).toByteArray()) }
        val answer = peer.inputStream.readBytes().decodeToString()
        Goldfish.need(peer.waitFor() == 0, "a Python with the module crypt (GUPPY_PYTHON, at most 3.12)")
        val pairs = (Json.parse(answer) as List<*>).map { it as List<*> }
        assertTrue(pairs.size == passwords.size * 6)
        for ((word, hash) in pairs) {
            assertTrue("$word $hash", CryptHash.verify(word as String, hash as String))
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
