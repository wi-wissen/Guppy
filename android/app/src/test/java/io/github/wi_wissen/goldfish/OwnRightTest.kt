package io.github.wi_wissen.goldfish

import android.app.AppOpsManager
import android.content.Context
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.admin.AndroidDeviceControl
import io.github.wi_wissen.goldfish.admin.OwnRight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The device owner could change every app-op of every app. Guppy takes five, for itself. */
@RunWith(AndroidJUnit4::class)
class OwnRightTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val ops = context.getSystemService(AppOpsManager::class.java)
    private val known = AppOpsManager::class.java.fields
        .filter { it.name.startsWith("OPSTR_") && it.type == String::class.java }.map { it.get(null) as String }.toSet() + OwnRight.entries.map { it.op }

    private fun modes(uid: Int, name: String) = known.associateWith { runCatching { ops.unsafeCheckOpNoThrow(it, uid, name) }.getOrNull() }

    @Test
    fun `only these five`() =
        assertEquals(setOf("android:project_media", "android:manage_external_storage", "android:write_settings", "android:system_alert_window", "android:get_usage_stats"), OwnRight.entries.map { it.op }.toSet())

    @Test
    fun `nothing else changes, neither for Guppy nor for another app`() {
        val other = "org.example.other"
        OwnRight.entries.forEach { ops.javaClass.getMethod("setMode", String::class.java, Integer.TYPE, String::class.java, Integer.TYPE).invoke(ops, it.op, Process.myUid(), context.packageName, AppOpsManager.MODE_IGNORED) }
        val before = modes(Process.myUid(), context.packageName)
        val otherBefore = modes(Process.myUid() + 1, other)
        OwnRight.entries.forEach(AndroidDeviceControl(context)::grantOwn)
        val after = modes(Process.myUid(), context.packageName)
        assertEquals(OwnRight.entries.map { it.op }.toSet(), known.filter { before[it] != after[it] }.toSet())
        assertTrue(OwnRight.entries.all { after[it.op] == AppOpsManager.MODE_ALLOWED })
        assertEquals(otherBefore, modes(Process.myUid() + 1, other))
    }

    @Test
    fun `one place in the app can do it`() {
        val places = File("src/main/java").walk().filter { it.extension == "kt" && "\"setMode\"" in it.readText() }.map { it.name }.toList()
        assertEquals(listOf("AndroidDeviceControl.kt"), places)
    }
}
