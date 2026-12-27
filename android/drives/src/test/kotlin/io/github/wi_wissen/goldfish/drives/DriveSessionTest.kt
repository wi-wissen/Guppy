// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

import io.github.wi_wissen.goldfish.config.Netdrive
import io.github.wi_wissen.goldfish.config.NetdriveService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class DriveSessionTest {
    private class FakeDrive(private val problem: DriveProblem?, private val opened: CountDownLatch? = null) : Drive {
        var closed = 0
        override fun connect() {
            problem?.let { throw DriveException(it) }
        }
        override fun stat(path: DrivePath) = DriveEntry(path, path.isRoot, 0, null, null)
        override fun list(folder: DrivePath): List<DriveEntry> = emptyList()
        override fun open(path: DrivePath) = object : DriveFile {
            override val entry = stat(path)
            override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int) = 0
            override fun close() {
                opened?.countDown()
            }
        }
        override fun write(path: DrivePath, source: File, replacing: DriveEntry?) = stat(path)
        override fun createFolder(path: DrivePath) = Unit
        override fun delete(path: DrivePath) = Unit
        override fun move(from: DrivePath, to: DrivePath) = Unit
        override fun close() {
            closed++
        }
    }

    private val made = ArrayList<Pair<String, FakeDrive>>()
    private val passwords = ArrayList<String>()

    private fun signIn(vararg problems: DriveProblem?, user: String = "mia"): DriveSession {
        val service = NetdriveService("Schule", null, problems.indices.map { Netdrive("Drive $it", "dav://s$it/") })
        val password = "secret".toCharArray()
        try {
            return DriveSession.signIn(service, user, password, { url, credentials ->
                passwords += String(credentials.password())
                FakeDrive(problems[made.size]).also { made += url to it }
            }, "x")
        } finally {
            assertTrue("the password is overwritten", password.all { it == '\u0000' })
        }
    }

    @Test
    fun aRefusedPasswordIsTriedNowhereElse() {
        assertEquals(DriveProblem.SIGN_IN, problem { signIn(DriveProblem.SIGN_IN, null, null) })
        assertEquals(1, made.size)
        assertEquals(1, made[0].second.closed)
    }

    @Test
    fun keepsTheDrivesThatWork() {
        val session = signIn(null, DriveProblem.UNREACHABLE, DriveProblem.SIGN_IN, null)
        assertEquals(listOf(null, DriveProblem.UNREACHABLE, DriveProblem.SIGN_IN, DriveProblem.SIGN_IN), session.drives.map { it.problem })
        assertEquals(3, made.size)
        assertEquals(listOf("secret", "secret", "secret"), passwords)
        assertEquals(DriveProblem.NOT_FOUND, problem { session.use("9") { } })
        session.abort()
        session.abort()
        assertEquals(1, made[0].second.closed)
    }

    @Test
    fun failsIfNothingWorks() {
        assertEquals(DriveProblem.UNREACHABLE, problem { signIn(DriveProblem.UNREACHABLE, DriveProblem.NOT_FOUND) })
        assertEquals(DriveProblem.SIGN_IN, problem { signIn(user = " ") })
    }

    @Test
    fun signOutWaitsForTransfers() {
        val session = signIn(null)
        val started = CountDownLatch(1)
        val go = CountDownLatch(1)
        val transfer = thread {
            session.use("0") {
                started.countDown()
                go.await()
            }
        }
        started.await()
        assertEquals(1, session.runningTransfers)
        assertFalse(session.signOut(50))
        // The person decided to wait: everything still works.
        assertTrue(session.use("0") { it.stat(DrivePath.ROOT) }.isFolder)
        var done = false
        val signOut = thread { done = session.signOut(5000) }
        while (signOut.state != Thread.State.TIMED_WAITING) Thread.sleep(1)
        assertEquals("nothing new begins", DriveProblem.CLOSED, problem { session.use("0") { } })
        assertEquals(0, made[0].second.closed)
        go.countDown()
        transfer.join()
        signOut.join(TimeUnit.SECONDS.toMillis(5))
        assertTrue(done)
        assertEquals(1, made[0].second.closed)
        assertTrue(session.signOut(0))
    }

    @Test
    fun anOpenFileIsATransfer() {
        val session = signIn(null)
        val file = session.open("0", DrivePath.ROOT.child("a"))
        assertFalse(session.signOut(10))
        file.close()
        file.close()
        assertEquals(0, session.runningTransfers)
        assertTrue(session.signOut(10))
        assertEquals(DriveProblem.CLOSED, problem { session.open("0", DrivePath.ROOT) })
    }

    @Test
    fun abortDoesNotWait() {
        val session = signIn(null)
        session.open("0", DrivePath.ROOT.child("a"))
        session.abort()
        assertEquals(1, made[0].second.closed)
        assertEquals(DriveProblem.CLOSED, problem { session.use("0") { } })
    }
}
