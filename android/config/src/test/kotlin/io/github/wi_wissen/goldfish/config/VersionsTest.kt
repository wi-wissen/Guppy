package io.github.wi_wissen.goldfish.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class VersionsTest {
    private val today = LocalDate.parse("2027-01-01")
    private val all = Versions("Guppy 0.1.0", UpdateProgress.LOADING, "13", LocalDate.parse("2026-01-05"), UpdateProgress.WAITING, LocalDate.parse("2026-12-30"), LocalDate.parse("2026-02-02"))

    @Test
    fun `the names of the protocol`() {
        assertEquals(
            mapOf(
                "image_version" to "Guppy 0.1.0", "image_state" to "loading", "android_version" to "13", "android_patch" to "2026-01-05",
                "android_state" to "waiting", "android_waiting_since" to "2026-12-30", "android_support_end" to "2026-02-02",
            ),
            all.toMap(),
        )
        assertEquals("nothing is sent for what is not known", mapOf("android_version" to "17"), Versions(android = "17").toMap())
    }

    @Test
    fun `what is worth a warning`() {
        assertTrue(all.isUnsupported(today))
        assertFalse("on the last day it is still supported", all.isUnsupported(LocalDate.parse("2026-02-02")))
        assertFalse("nobody knows the version", Versions(android = "19").isUnsupported(today))
        assertTrue(all.isPatchOld(today))
        assertFalse(Versions(patch = today.minusDays(180)).isPatchOld(today))
        assertTrue(Versions(patch = today.minusDays(181)).isPatchOld(today))
        assertFalse(Versions(android = "16").isPatchOld(today))
    }
}
