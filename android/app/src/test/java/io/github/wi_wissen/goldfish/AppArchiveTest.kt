package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.ApkFiles.apk
import io.github.wi_wissen.goldfish.ApkFiles.manifest
import io.github.wi_wissen.goldfish.ApkFiles.with
import io.github.wi_wissen.goldfish.ApkFiles.zip
import io.github.wi_wissen.goldfish.apps.ApkManifest
import io.github.wi_wissen.goldfish.apps.AppArchive
import io.github.wi_wissen.goldfish.apps.ArchiveException
import io.github.wi_wissen.goldfish.apps.ArchiveProblem
import io.github.wi_wissen.goldfish.apps.DeviceTraits
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.Random

class AppArchiveTest {
    @get:Rule val folder = TemporaryFolder()
    private val out get() = File(folder.root, "out")
    private fun archive(
        sdk: Int = 34,
        abis: List<String> = listOf("arm64-v8a", "armeabi-v7a"),
        density: Int = 280,
        limits: AppArchive.Limits = AppArchive.Limits(),
    ) = AppArchive(DeviceTraits(sdk, abis, density, setOf("de", "en")), limits)

    private fun part(split: String, name: String = "org.example.app", version: Int = 7, minSdk: Int = 23) = apk(name, version, split, minSdk)
    private fun AppArchive.splits(bytes: ByteArray, name: String = "app.apks") =
        open(File(folder.root, "file").with(bytes), name, out).use { app -> app.parts.map { ApkManifest.parse(java.util.zip.ZipFile(it).use { zip -> zip.getInputStream(zip.getEntry("AndroidManifest.xml")).readBytes() }).split }.toSet() }

    private fun refused(problem: ArchiveProblem, bytes: ByteArray, name: String = "app.xapk", archive: AppArchive = archive()) {
        assertEquals(problem, assertThrows(ArchiveException::class.java) { archive.open(File(folder.root, "file").with(bytes), name, out) }.problem)
        assertTrue("nothing is left", out.listFiles().isNullOrEmpty())
    }

    @Test
    fun `a manifest in both spellings`() {
        for (utf8 in listOf(false, true)) {
            assertEquals(ApkManifest("org.example.app", 7, "1.7", null, 26), ApkManifest.parse(manifest("org.example.app", 7, minSdk = 26, utf8 = utf8)))
            assertEquals("config.de", ApkManifest.parse(manifest("org.example.app", 7, "config.de", utf8 = utf8)).split)
        }
    }

    @Test
    fun `a broken manifest is an error and nothing else`() {
        val good = manifest("org.example.app", 7, "config.de")
        val random = Random(1)
        repeat(20_000) {
            val bad = good.copyOf(if (it % 3 == 0) random.nextInt(good.size) else good.size)
            repeat(1 + random.nextInt(4)) { if (bad.isNotEmpty()) bad[random.nextInt(bad.size)] = random.nextInt().toByte() }
            try {
                ApkManifest.parse(bad)
            } catch (_: IOException) {
                // the only exception that may come out
            }
        }
        assertThrows(IOException::class.java) { ApkManifest.parse(manifest("no-package", 7)) }
    }

    @Test
    fun `a whole APK stays as it is`() {
        val file = File(folder.root, "app.apk").with(apk())
        archive().open(file, "app.apk", out).use {
            assertEquals(file, it.base)
            assertTrue(it.parts.isEmpty() && it.extras.isEmpty() && !out.exists())
        }
        assertTrue("and is not deleted with it", file.exists())
        refused(ArchiveProblem.ONLY_A_PART, part("config.de"), "split.apk")
    }

    private val parts = arrayOf(
        "base.apk" to apk(), "a.apk" to part("config.arm64_v8a"), "b.apk" to part("config.armeabi_v7a"), "c.apk" to part("config.x86_64"),
        "d.apk" to part("config.hdpi"), "e.apk" to part("config.xhdpi"), "f.apk" to part("config.xxhdpi"),
        "g.apk" to part("config.de"), "h.apk" to part("config.en"), "i.apk" to part("config.fr"), "j.apk" to part("config.pt_BR"),
        "k.apk" to part("camera"), "l.apk" to part("camera.config.x86_64"), "m.apk" to part("camera.config.xhdpi"), "n.apk" to part("camera.config.de"),
    )

    @Test
    fun `only the parts for this tablet`() {
        val all = zip("manifest.json" to "{}".toByteArray(), "icon.png" to ByteArray(9), *parts)
        val here = setOf("config.arm64_v8a", "config.xhdpi", "config.de", "config.en", "camera", "camera.config.xhdpi", "camera.config.de")
        assertEquals("the names of the files say nothing, so any order", here, archive().splits(all))
        assertEquals("an older processor", here - "config.arm64_v8a" + "config.armeabi_v7a", archive(abis = listOf("armeabi-v7a")).splits(all))
        assertEquals("sharper than any part", here - "config.xhdpi" + "config.xxhdpi", archive(density = 640).splits(all))
        refused(ArchiveProblem.WRONG_PROCESSOR, all, archive = archive(abis = listOf("riscv64")))
        assertEquals("parts that are not packed", here, archive().splits(zip(*parts, stored = true)))
    }

    @Test
    fun `the form for this version of Android`() {
        val all = zip(
            "standalones/standalone-xhdpi.apk" to apk(minSdk = 19), "splits/base-master.apk" to apk(minSdk = 21), "splits/base-master_2.apk" to apk(minSdk = 28),
            "splits/base-de.apk" to part("config.de", minSdk = 21), "splits/base-de_2.apk" to part("config.de", minSdk = 28), "splits/new.apk" to part("news", minSdk = 99),
        )
        archive().open(File(folder.root, "x").with(all), "app.apks", out).use { app ->
            assertEquals(28, app.manifest.minSdk)
            assertEquals(1, app.parts.size)
        }
        refused(ArchiveProblem.TOO_OLD_ANDROID, zip("base.apk" to apk(minSdk = 99)))
    }

    @Test
    fun `extra files get a name of our own`() {
        val extra = ByteArray(50_000) { 7 }
        val all = zip("org.example.app.apk" to apk(), "Android/obb/org.example.app/main.12.org.example.app.obb" to extra, "../../../sdcard/patch.12.org.example.app.obb" to extra)
        archive().open(File(folder.root, "x").with(all), "app.xapk", out).use { app ->
            assertEquals(setOf("main.12.org.example.app.obb", "patch.12.org.example.app.obb"), app.extras.map { it.name }.toSet())
            assertTrue(app.extras.all { it.file.parentFile == out })
            assertArrayEquals(extra, app.extras.first().file.readBytes())
        }
        assertTrue("gone with the archive", !out.exists())
        refused(ArchiveProblem.MIXED, zip("a.apk" to apk(), "main.1.org.example.other.obb" to extra))
        refused(ArchiveProblem.MIXED, zip("a.apk" to apk(), "main.1.org.example.app.obb" to extra, "x/main.2.org.example.app.obb" to extra))
    }

    @Test
    fun `what does not belong together, and what is no app`() {
        refused(ArchiveProblem.MIXED, zip("a.apk" to apk(), "b.apk" to part("config.de", version = 8)))
        refused(ArchiveProblem.MIXED, zip("a.apk" to apk(), "b.apk" to apk("org.example.other")))
        refused(ArchiveProblem.ONLY_A_PART, zip("b.apk" to part("config.de")))
        refused(ArchiveProblem.DAMAGED, zip("readme.txt" to ByteArray(3)))
        refused(ArchiveProblem.DAMAGED, zip("a.apk" to ByteArray(300)))
        refused(ArchiveProblem.DAMAGED, zip("a.apk" to apk()).copyOf(200))
        refused(ArchiveProblem.DAMAGED, ByteArray(0))
        refused(ArchiveProblem.DAMAGED, "<html>".toByteArray(), "app.xapk")
        refused(ArchiveProblem.ENCRYPTED, ByteArray(500) { 1 }, "App.APKM")
    }

    @Test
    fun `a small file does not become a large one`() {
        val zeros = ByteArray(3_000_000)
        val small = AppArchive.Limits(entries = 20, parts = 3, bytes = 2_000_000, part = 1_000_000)
        refused(ArchiveProblem.TOO_LARGE, zip("a.apk" to apk(more = arrayOf("x" to ByteArray(9))), "b.apk" to zip("big" to zeros, "AndroidManifest.xml" to manifest("org.example.app", 7, "x"))), archive = archive(limits = small))
        refused(ArchiveProblem.TOO_LARGE, zip("a.apk" to apk(), "main.1.org.example.app.obb" to zeros), archive = archive(limits = small))
        refused(ArchiveProblem.TOO_LARGE, zip(*parts), archive = archive(limits = small))
        refused(ArchiveProblem.TOO_LARGE, zip("a.apk" to apk(), *Array(30) { "f$it" to ByteArray(0) }), archive = archive(limits = small))
    }
}
