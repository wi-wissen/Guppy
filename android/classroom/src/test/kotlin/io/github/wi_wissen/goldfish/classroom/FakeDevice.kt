// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.SchoolKey
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** A tablet without Android: writes down what is asked of it. */
internal class FakeDevice : PupilDevice {
    val calls = LinkedBlockingQueue<String>()

    /** Blocks that cannot be switched on. */
    val broken = HashSet<Block>()

    override fun setLocked(on: Boolean) { calls += "locked $on" }
    override fun setBlock(block: Block, on: Boolean, settings: WebfilterSettings?): Boolean {
        calls += "${block.id} $on" + (settings?.let { " $it" } ?: "")
        return on && block !in broken
    }
    override fun reboot() { calls += "reboot" }
    override fun reset() { calls += "reset" }
    override fun setKiosk(wanted: Restriction, minutes: Int): Restriction {
        val what = listOfNotNull(wanted.packages.toString(), "home".takeIf { wanted.home }, wanted.set.ifEmpty { null }, wanted.addresses.takeIf { it.isNotEmpty() })
        calls += "kiosk ${what.joinToString(" ")} $minutes"
        return when {
            wanted.set == "Leer" -> Restriction.NONE // nothing of it is installed
            wanted.home || wanted.set.isNotEmpty() -> wanted.copy(packages = listOf("org.example.text"))
            else -> wanted
        }
    }
    override fun kioskIcon(item: String): IntArray? = when (item) {
        "org.example.maths" -> null
        "org.example.text" -> error("the app has just been removed")
        else -> ICON
    }
    override fun notifyReboot(seconds: Int) { calls += "notice $seconds" }
    override fun checkForUpdates() { calls += "update" }
    /** When overview pictures were made, in ns: the service's own pace, however slow the computer is. */
    val thumbnails = java.util.concurrent.CopyOnWriteArrayList<Long>()

    override fun encodeThumbnail(thumbnail: Frame): ByteArray = thumbnails.add(System.nanoTime()).let { Pictures.encode(thumbnail.pixels, thumbnail.width, thumbnail.height, 60) }
    override fun input(event: RemoteInput) { calls += event.toString() }

    fun next(): String = calls.poll(5, TimeUnit.SECONDS) ?: throw AssertionError("the device was asked for nothing")
}

internal val ICON = IntArray(KIOSK_ICON_SIZE * KIOSK_ICON_SIZE) { it * 0x01030507 }
internal val KIOSK_APPS = listOf(KioskApp("org.example.maths", "Mathe"), KioskApp("org.example.text", "Text"))
internal val KIOSK_OFFERS = KioskOffers(true, listOf("Klassenarbeit", "Leer"), listOf(KioskPage("https://anton.example/a?b=1", "ANTON")), icons = true)

internal fun pupilConfig(school: SchoolKey, name: String = "r204-07", boot: String = "1", port: Int = 0, features: Set<Feature> = Feature.ANDROID, offers: KioskOffers = KIOSK_OFFERS) =
    DeviceKey.generate().let { key ->
        PupilConfig(name, name.substringBefore('-'), name.substringAfter('-'), school.public, key, HostCertificate.sign(school, key, name), boot, features, KIOSK_APPS, offers, port)
    }

internal fun <T : Any> eventually(what: String, seconds: Int = 6, block: () -> T?): T {
    val end = System.nanoTime() + seconds * 1_000_000_000L
    while (true) {
        block()?.let { return it }
        if (System.nanoTime() > end) throw AssertionError("not in $seconds s: $what")
        Thread.sleep(10)
    }
}
