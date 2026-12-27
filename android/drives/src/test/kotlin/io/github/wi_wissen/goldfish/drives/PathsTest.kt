// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PathsTest {
    @Test
    fun aPathNeverLeavesTheDrive() {
        for (name in listOf("", ".", "..", "a/b", "a\\b", "/", "a\u0000", "a\nb", "\ud800", "x".repeat(256), "ü".repeat(128))) {
            assertEquals(name, DriveProblem.BAD_NAME, problem { DrivePath.ROOT.child(name) })
        }
        for (text in listOf("/", "a//b", "a/../b", "/a", "a/", "..")) {
            assertEquals(text, DriveProblem.BAD_NAME, problem { DrivePath.parse(text) })
        }
        for (name in listOf("...", " ", "a:b", "ä🐟", "%2e%2e", "-rf", "x".repeat(255))) assertTrue(name, DrivePath.isName(name))
    }

    @Test
    fun pathsAreReadBack() {
        val path = DrivePath.ROOT.child("a").child("b c")
        assertEquals(path, DrivePath.parse(path.toString()))
        assertEquals(DrivePath.ROOT, DrivePath.parse(""))
        assertEquals("b c", path.name)
        assertEquals(DrivePath.ROOT.child("a"), path.parent)
        assertTrue(path.startsWith(path.parent!!) && path.startsWith(DrivePath.ROOT) && !path.parent!!.startsWith(path))
        assertFalse(DrivePath.ROOT.child("ab").startsWith(DrivePath.ROOT.child("a")))
    }

    @Test
    fun addresses() {
        assertEquals(DriveAddress("smb", "server", null, listOf("Klasse 7a", "mia")), DriveAddress.of("smb://Server/Klasse%207a//{user}/", "mia"))
        assertEquals(DriveAddress("davs", "2001:db8::1", 8443, emptyList()), DriveAddress.of("davs://[2001:DB8::1]:8443/", "a"))
        assertEquals(listOf("mia.müller+1 50%", "a+b"), DriveAddress.of("dav://s/{user}/a+b", "mia.müller+1 50%").folders)
        assertEquals(listOf("mia$"), DriveAddress.of("smb://s/{user}$", "mia").folders)
        assertEquals(listOf("100%", "%zz"), DriveAddress.of("smb://s/100%/%zz", "a").folders)
    }

    /** `{user}` stands for a folder; a user name cannot lead to another one. */
    @Test
    fun aUserNameStaysInItsFolder() {
        for (user in listOf("..", ".", "a/b", "../mia", "a\\b", "a\u0000")) {
            assertEquals(user, DriveProblem.SIGN_IN, problem { DriveAddress.of("smb://s/{user}", user) })
        }
        assertEquals(listOf("home", "%2e%2e"), DriveAddress.of("smb://s/home/{user}", "%2e%2e").folders)
        assertEquals(DriveProblem.NOT_FOUND, problem { DriveAddress.of("smb://s/a/%2e%2e", "mia") })
        assertEquals(DriveProblem.NOT_FOUND, problem { DriveAddress.of("smb://s/%ff", "mia") })
    }

    @Test
    fun namesOfDrives() {
        assertEquals("Tausch / alt", driveName("Tausch / alt", "mia", "x"))
        assertEquals("Ordner von mia", driveName("Ordner von {user}", "mia", "x"))
        assertEquals("a b c", driveName("{user}", " a/b\\\n\u202e c ", "x"))
        assertEquals("Ordner", driveName("Ordner {user}", "\u0007", "x"))
        assertEquals("Netzlaufwerk", driveName("{user}", "//", "Netzlaufwerk"))
        assertEquals(64, driveName("{user}", "m".repeat(500), "x").length)
    }

    @Test
    fun credentials() {
        Credentials.of(" SCHULE\\mia ", "x".toCharArray(), "OTHER", smb = true).use { assertEquals("mia" to "SCHULE", it.user to it.domain) }
        Credentials.of("mia", "x".toCharArray(), "OTHER", smb = true).use { assertEquals("mia" to "OTHER", it.user to it.domain) }
        val dav = Credentials.of("a\\mia", "secret".toCharArray(), "OTHER", smb = false)
        assertEquals("a\\mia" to "", dav.user to dav.domain)
        assertFalse("secret" in dav.toString() || "mia" in dav.toString())
        dav.close()
        assertEquals(DriveProblem.CLOSED, problem { dav.password() })
    }
}
