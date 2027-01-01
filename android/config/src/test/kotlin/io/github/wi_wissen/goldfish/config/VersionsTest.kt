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
        assertEquals(all, Versions.read(all.toMap()))
        assertEquals("nothing is sent for what is not known", mapOf("android_version" to "17"), Versions(android = "17").toMap())
    }

    @Test
    fun `nothing from another device is believed`() {
        assertEquals(Versions.NONE, Versions.read(null))
        assertEquals(Versions.NONE, Versions.read(listOf("14")))
        assertEquals(Versions.NONE, Versions.read(mapOf("android_state" to "hacked", "android_patch" to "yesterday", "android_waiting_since" to 5, "android_support_end" to "2026-13-40")))
        assertEquals(Versions("x".repeat(40), android = "1<4"), Versions.read(mapOf("image_version" to "x".repeat(500), "android_version" to "1<4\u202e\n")))
    }

    @Test
    fun `what is worth a warning`() {
        assertTrue(all.isUnsupported(today))
        assertFalse("on the last day it is still supported", all.isUnsupported(LocalDate.parse("2026-02-02")))
        assertFalse("nobody knows the version", Versions(android = "19").isUnsupported(today))
        assertTrue(all.isPatchOld(today))
        assertFalse(Versions(patch = LocalDate.parse("2026-07-01")).isPatchOld(today))
        assertTrue(Versions(patch = LocalDate.parse("2026-06-30")).isPatchOld(today))
        assertFalse(Versions(android = "16").isPatchOld(today))
    }
}
