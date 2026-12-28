package io.github.wi_wissen.goldfish.apps

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/** Why a file with an app is not taken. */
enum class ArchiveProblem {
    /** No app in it, or it breaks off. */
    DAMAGED,

    /** An APKM of the older kind, which only the app of its website can open. */
    ENCRYPTED,
    TOO_LARGE, NO_SPACE,

    /** One part of an app without the app itself. */
    ONLY_A_PART,

    /** The parts are of different apps, versions or makers. */
    MIXED,
    WRONG_PROCESSOR, TOO_OLD_ANDROID,
}

class ArchiveException(val problem: ArchiveProblem, cause: Throwable? = null) : IOException(problem.name, cause)

/** What the parts of an app are chosen for. */
class DeviceTraits(val sdk: Int, val abis: List<String>, val density: Int, val languages: Set<String>)

/** Extra files that some large apps want in a folder of their own. [name] is put together here, never taken from the file. */
class ExtraFile(val name: String, val file: File)

/** The files to install, in a folder of their own that goes with [close]. */
class UnpackedApp(val manifest: ApkManifest, val base: File, val parts: List<File>, val extras: List<ExtraFile>, private val folder: File?) : Closeable {
    override fun close() {
        folder?.deleteRecursively()
    }
}

/**
 * An app as one APK or as its parts in one ZIP file: .apks (bundletool, SAI), .xapk (APKPure) and .apkm (APKMirror). They
 * differ in what stands beside the parts, and that is not needed: every part says itself what it is.
 *
 * Nothing in the file is trusted. No name of an entry is used as a path, every size is counted while reading, and only
 * the parts for this tablet are unpacked. That the parts are genuine is checked by Android when it installs them.
 */
class AppArchive(val device: DeviceTraits, private val limits: Limits = Limits()) {
    class Limits(
        val entries: Int = 5_000,
        val parts: Int = 500,
        /** Of everything that is unpacked. */
        val bytes: Long = 4L shl 30,
        val part: Long = 2L shl 30,
    )

    private class Part(val entry: ZipEntry, val manifest: ApkManifest)

    /** [name]: as the person knows the file. [folder] must be empty or not there. Throws [ArchiveException]. */
    fun open(file: File, name: String, folder: File): UnpackedApp {
        try {
            if (!isZip(file)) throw ArchiveException(if (name.endsWith(".apkm", ignoreCase = true)) ArchiveProblem.ENCRYPTED else ArchiveProblem.DAMAGED)
            ZipFile(file).use { zip ->
                val entries = zip.entries().asSequence().take(limits.entries + 1).filter { !it.isDirectory }.toList()
                if (zip.size() > limits.entries) throw ArchiveException(ArchiveProblem.TOO_LARGE)
                val own = entries.find { it.name == MANIFEST }
                if (own != null) {
                    val manifest = zip.getInputStream(own).use { ApkManifest.parse(it) }
                    if (manifest.split != null) throw ArchiveException(ArchiveProblem.ONLY_A_PART)
                    return UnpackedApp(manifest, file, emptyList(), emptyList(), null)
                }
                val unpacked = Budget(limits.bytes)
                val apks = entries.filter { it.name.endsWith(".apk", ignoreCase = true) }
                if (apks.isEmpty()) throw ArchiveException(ArchiveProblem.DAMAGED)
                if (apks.size > limits.parts) throw ArchiveException(ArchiveProblem.TOO_LARGE)
                val looked = Budget(limits.bytes)
                val chosen = choose(apks.map { Part(it, manifest(zip, it, looked)) })
                val manifest = chosen.first().manifest
                val extras = extras(entries, manifest.packageName)
                val needed = (chosen.map { it.entry } + extras.values).sumOf { maxOf(it.size, 0L) }
                if (folder.deleteRecursively().not() || !folder.mkdirs()) throw ArchiveException(ArchiveProblem.NO_SPACE)
                if (needed > folder.usableSpace) throw ArchiveException(ArchiveProblem.NO_SPACE)
                try {
                    fun unpack(entry: ZipEntry, target: String) = File(folder, target).also { file ->
                        zip.getInputStream(entry).use { input -> file.outputStream().use { unpacked.copy(input, it, limits.part) } }
                    }
                    val files = chosen.mapIndexed { at, part -> unpack(part.entry, "$at.apk") }
                    val signers = files.map { SigningBlock.of(it)?.bytes?.let(SigningBlock::signers) }
                    if (signers.distinct().size != 1) throw ArchiveException(ArchiveProblem.MIXED)
                    return UnpackedApp(manifest, files.first(), files.drop(1), extras.entries.mapIndexed { at, (name, entry) -> ExtraFile(name, unpack(entry, "$at.obb")) }, folder)
                } catch (e: Exception) {
                    folder.deleteRecursively()
                    throw e
                }
            }
        } catch (e: ArchiveException) {
            throw e
        } catch (e: IOException) {
            throw ArchiveException(ArchiveProblem.DAMAGED, e)
        } catch (e: RuntimeException) { // names that are no text, entries without data
            throw ArchiveException(ArchiveProblem.DAMAGED, e)
        }
    }

    /** An app in several parts, whatever the file is called. A single APK is left to Android. */
    fun isArchive(file: File): Boolean = try {
        isZip(file) && ZipFile(file).use { it.getEntry(MANIFEST) == null }
    } catch (_: IOException) {
        false
    }

    private fun isZip(file: File): Boolean = file.inputStream().use { it.read() == 'P'.code && it.read() == 'K'.code }

    /** Read through the part without unpacking it: most parts are for other tablets. */
    private fun manifest(zip: ZipFile, entry: ZipEntry, looked: Budget): ApkManifest {
        ZipInputStream(zip.getInputStream(entry)).use { inside ->
            repeat(MAX_INSIDE) {
                val found = inside.nextEntry ?: throw ArchiveException(ArchiveProblem.DAMAGED)
                if (found.name == MANIFEST) return ApkManifest.parse(inside)
                looked.copy(inside, null, limits.part) // it may grow while it is read, too
            }
        }
        throw ArchiveException(ArchiveProblem.TOO_LARGE)
    }

    /** The app itself first, then its parts for this tablet. */
    private fun choose(all: List<Part>): List<Part> {
        val identity = all.map { it.manifest.packageName to it.manifest.versionCode }.distinct()
        if (identity.size != 1) throw ArchiveException(ArchiveProblem.MIXED)
        val apps = all.filter { it.manifest.split == null }
        if (apps.isEmpty()) throw ArchiveException(ArchiveProblem.ONLY_A_PART)
        // bundletool can put several forms of the same app into one file: for each range of versions of Android, and whole
        // ones for tablets that know no parts.
        fun List<Part>.best(): Part? = filter { it.manifest.minSdk <= device.sdk }.maxWithOrNull(compareBy({ it.manifest.minSdk }, { !it.entry.name.startsWith("standalones/") }))
        val app = apps.best() ?: throw ArchiveException(ArchiveProblem.TOO_OLD_ANDROID)
        val parts = all.filter { it.manifest.split != null }.groupBy { it.manifest.split!! }.mapNotNull { (_, same) -> same.best() }
        val chosen = mutableListOf(app)
        for ((module, own) in parts.groupBy { moduleOf(it.manifest.split!!) }) {
            val byTrait = own.associateBy { traitOf(it.manifest.split!!) }
            chosen += own.filter { traitOf(it.manifest.split!!) is Trait.Other }
            chosen += own.filter { (traitOf(it.manifest.split!!) as? Trait.Language)?.code in device.languages }
            val processors = byTrait.keys.filterIsInstance<Trait.Processor>()
            val processor = device.abis.firstNotNullOfOrNull { abi -> processors.find { it.abi == abi } }
            if (processor != null) chosen += byTrait.getValue(processor)
            if (processor == null && processors.isNotEmpty() && module.isEmpty()) throw ArchiveException(ArchiveProblem.WRONG_PROCESSOR)
            // Too large is only scaled down, too small gets blurred.
            val densities = byTrait.keys.filterIsInstance<Trait.Density>().sortedBy { it.dpi }
            (densities.find { it.dpi >= device.density } ?: densities.lastOrNull())?.let { chosen += byTrait.getValue(it) }
        }
        return chosen
    }

    private sealed interface Trait {
        data class Processor(val abi: String) : Trait
        data class Density(val dpi: Int) : Trait
        data class Language(val code: String) : Trait

        /** A piece of the app itself, or something this tablet decides nothing about. */
        data class Other(val name: String) : Trait
    }

    /** "config.de" belongs to the app itself, "camera.config.de" to its piece "camera". */
    private fun moduleOf(split: String): String = split.substringBefore("config.", split).removeSuffix(".").let { if (split.startsWith("config.")) "" else it }

    private fun traitOf(split: String): Trait {
        val value = if (split.startsWith("config.")) split.removePrefix("config.") else split.substringAfter(".config.", "")
        val abi = PROCESSORS[value]
        val dpi = DENSITIES[value]
        return when {
            value.isEmpty() -> Trait.Other(split)
            abi != null -> Trait.Processor(abi)
            dpi != null -> Trait.Density(dpi)
            LANGUAGE.matches(value) -> Trait.Language(value.substringBefore('_').substringBefore('-').lowercase())
            else -> Trait.Other(split)
        }
    }

    /** By the name they get: "main.12.org.example.app.obb", at most one main and one patch. */
    private fun extras(entries: List<ZipEntry>, packageName: String): Map<String, ZipEntry> {
        val pattern = Regex("(main|patch)\\.([0-9]{1,10})\\.${Regex.escape(packageName)}\\.obb")
        val found = entries.mapNotNull { entry -> pattern.matchEntire(entry.name.substringAfterLast('/'))?.let { Triple(it.groupValues[1], it.groupValues[2].toLong(), entry) } }
        if (found.map { it.first }.distinct().size != found.size) throw ArchiveException(ArchiveProblem.MIXED)
        // Extra files of another kind would be missed by the app without a word.
        if (entries.count { it.name.endsWith(".obb", ignoreCase = true) } != found.size) throw ArchiveException(ArchiveProblem.MIXED)
        return found.associate { (kind, version, entry) -> "$kind.$version.$packageName.obb" to entry }
    }

    /** Counts what really comes out: the sizes in the file can be wrong on purpose. */
    private class Budget(private var left: Long) {
        /** [output] null: only to get over it. */
        fun copy(input: InputStream, output: OutputStream?, most: Long) {
            val buffer = ByteArray(128 * 1024)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) return
                total += count
                if (total > most) throw ArchiveException(ArchiveProblem.TOO_LARGE)
                left -= count
                if (left < 0) throw ArchiveException(ArchiveProblem.TOO_LARGE)
                output?.write(buffer, 0, count)
            }
        }
    }

    private companion object {
        const val MANIFEST = "AndroidManifest.xml"

        /** A large app has some ten thousand files, and the manifest is one of the first. */
        const val MAX_INSIDE = 100_000
        val PROCESSORS = listOf("arm64-v8a", "armeabi-v7a", "armeabi", "x86_64", "x86", "mips", "mips64", "riscv64").associateBy { it.replace('-', '_') }
        val DENSITIES = mapOf("ldpi" to 120, "mdpi" to 160, "tvdpi" to 213, "hdpi" to 240, "xhdpi" to 320, "xxhdpi" to 480, "xxxhdpi" to 640)
        val LANGUAGE = Regex("[a-z]{2,3}([_-][A-Za-z0-9]{2,8})*")
    }
}
