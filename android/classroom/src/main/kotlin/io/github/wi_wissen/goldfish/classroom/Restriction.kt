// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

/**
 * What a tablet is restricted to, as a wish of the teacher and as what is in force. A wish has either [home], or
 * [set], or [packages] and [addresses]; nothing at all ends the restriction. In force, [packages] and [addresses] say
 * what the start page or the set stands for on this tablet.
 */
public data class Restriction(
    val packages: List<String> = emptyList(),
    /** Websites. */
    val addresses: List<String> = emptyList(),
    /** The name of a list of the school (`app_sets` in `android.json`). */
    val set: String = "",
    /** What the school has put on the start page. */
    val home: Boolean = false,
) {
    val isEmpty: Boolean get() = packages.isEmpty() && addresses.isEmpty() && set.isEmpty() && !home

    public companion object {
        public val NONE: Restriction = Restriction()
    }
}

/** An app the teacher can choose. */
public data class KioskApp(val packageName: String, val label: String)

/** A website the teacher can choose. */
public data class KioskPage(val address: String, val label: String)

/**
 * What a tablet can be restricted to, beside its apps. The lists of the school stay on the tablet and are only named:
 * so they are never outdated on the teacher's device, and they need no room in a message.
 */
public data class KioskOffers(
    val home: Boolean = false,
    val sets: List<String> = emptyList(),
    /** The bookmarks of the school. Each may be all that stays, also one that opens in the browser otherwise. */
    val pages: List<KioskPage> = emptyList(),
    /** The tablet answers questions for the icons of its apps and websites ([PupilDevice.kioskIcon]). */
    val icons: Boolean = false,
) {
    /** The same with valid entries only, as it goes over the network. */
    internal fun clean() = KioskOffers(
        home,
        sets.map(::visibleName).filter { it.isNotEmpty() }.distinct().take(MAX_KIOSK_SETS),
        pages.filter { isAddress(it.address) }.distinctBy { it.address }.take(MAX_KIOSK_PAGES)
            .map { KioskPage(it.address, visibleName(it.label).ifEmpty { it.address }) },
        icons,
    )

    /** Without its last websites and sets, if it would not fit into a message beside [apps]: umlauts take six bytes there. */
    internal fun fitting(apps: List<KioskApp>): KioskOffers {
        val room = OFFERS_ROOM - apps.sumOf { 2 * it.packageName.length + Json.write(mapOf("name" to it.label)).length }
        var fitting = this
        // Twice, because all of it can be in force as well.
        while (2 * Json.write(fitting.toMap()).length > room && fitting.pages.size + fitting.sets.size > 0) {
            fitting = if (fitting.pages.size * 2 >= fitting.sets.size) fitting.copy(pages = fitting.pages.dropLast(1)) else fitting.copy(sets = fitting.sets.dropLast(1))
        }
        return fitting
    }

    internal fun toMap() = linkedMapOf("home" to home, "sets" to sets, "pages" to pages.map { linkedMapOf("address" to it.address, "name" to it.label) }, "icons" to icons)

    internal companion object {
        fun read(value: Any?): KioskOffers {
            val map = value as? Map<*, *> ?: return KioskOffers()
            return KioskOffers(
                map["home"] == true,
                (map["sets"] as? List<*>).orEmpty().take(MAX_KIOSK_SETS).filterIsInstance<String>(),
                (map["pages"] as? List<*>).orEmpty().take(MAX_KIOSK_PAGES).mapNotNull { entry ->
                    val page = entry as? Map<*, *>
                    (page?.get("address") as? String)?.let { KioskPage(it, page["name"] as? String ?: "") }
                },
                map["icons"] == true,
            ).clean()
        }
    }
}

/**
 * The icon of an app or a website, [KIOSK_ICON_SIZE] pixels wide and high. It goes over the network as plain red, green,
 * blue and opacity: the file of an image could attack the decoder of the teacher's device.
 */
internal fun iconBytes(pixels: IntArray): ByteArray? {
    if (pixels.size != KIOSK_ICON_SIZE * KIOSK_ICON_SIZE) return null
    val bytes = ByteArray(pixels.size * 4)
    pixels.forEachIndexed { at, argb -> for (part in 0..3) bytes[at * 4 + part] = (argb ushr ICON_SHIFTS[part]).toByte() }
    return bytes
}

internal fun iconPixels(bytes: ByteArray?): IntArray? {
    if (bytes?.size != KIOSK_ICON_SIZE * KIOSK_ICON_SIZE * 4) return null
    return IntArray(bytes.size / 4) { at -> (0..3).fold(0) { argb, part -> argb or ((bytes[at * 4 + part].toInt() and 0xff) shl ICON_SHIFTS[part]) } }
}

private val ICON_SHIFTS = intArrayOf(16, 8, 0, 24)

/** What of this wish a tablet offers; null: nothing. The end of it ([Restriction.isEmpty]) is always offered. */
internal fun Restriction.within(apps: List<KioskApp>, offers: KioskOffers): Restriction? = when {
    isEmpty -> this
    home -> Restriction(home = true).takeIf { offers.home }
    set.isNotEmpty() -> Restriction(set = visibleName(set)).takeIf { it.set in offers.sets }
    else -> Restriction(
        packages.filter { name -> apps.any { it.packageName == name } },
        addresses.filter { address -> offers.pages.any { it.address == address } },
    ).takeUnless { it.isEmpty }
}

/** The command "kiosk", or null if it asks for something that is none. Only a command that names nothing at all is the end. */
internal fun readWish(header: Map<String, Any?>): Restriction? = when {
    header["home"] == true -> Restriction(home = true)
    "set" in header -> visibleName(header["set"]).takeIf { it.isNotEmpty() }?.let { Restriction(set = it) }
    else -> Restriction(cleanPackages(header["packages"]), cleanAddresses(header["addresses"])).takeUnless {
        it.isEmpty && ((header["packages"] as? List<*>).orEmpty().isNotEmpty() || (header["addresses"] as? List<*>).orEmpty().isNotEmpty())
    }
}

/** The keys of the command. */
internal fun Restriction.toWish(): List<Pair<String, Any?>> = when {
    home -> listOf("home" to true)
    set.isNotEmpty() -> listOf("set" to set)
    else -> listOf("packages" to packages) + if (addresses.isEmpty()) emptyList() else listOf("addresses" to addresses)
}

public const val KIOSK_ICON_SIZE: Int = 64
internal const val MAX_KIOSK_APPS = 60
internal const val MAX_KIOSK_SETS = 100

/** Also so that everything fits into one message beside the apps. */
internal const val MAX_KIOSK_PAGES = 40
internal val KIOSK_MINUTES = 1..480

/** What a message of 64 KiB has for all of this. */
private const val OFFERS_ROOM = 54 * 1024
private const val MAX_ADDRESS = 300
private const val MAX_NAME = 40
private val ADDRESS = Regex("https?://[^/?#@\\\\]+([/?#].*)?", RegexOption.IGNORE_CASE)

/** Nothing that people cannot see, and no other blank than the space: both sides must arrive at the same name. */
private val HIDDEN = setOf(
    CharCategory.CONTROL, CharCategory.FORMAT, CharCategory.SURROGATE, CharCategory.PRIVATE_USE, CharCategory.UNASSIGNED,
    CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR, CharCategory.SPACE_SEPARATOR,
)

private fun isVisible(codePoint: Int) = codePoint == ' '.code || HIDDEN.none { it.value == Character.getType(codePoint) }

/** The name of a set or a website: at most 40 visible characters. */
internal fun visibleName(value: Any?): String {
    if (value !is String) return ""
    val text = StringBuilder()
    value.codePoints().filter(::isVisible).forEach(text::appendCodePoint)
    val name = text.toString().trim()
    return name.substring(0, name.offsetByCodePoints(0, minOf(MAX_NAME, name.codePointCount(0, name.length)))).trim()
}

private fun isAddress(value: String) =
    value.length <= MAX_ADDRESS && ' ' !in value && value.codePoints().allMatch(::isVisible) && ADDRESS.matches(value)

internal fun cleanAddresses(value: Any?): List<String> =
    (value as? List<*>).orEmpty().take(MAX_KIOSK_PAGES).filterIsInstance<String>().filter(::isAddress).distinct()

/** The valid package names of a list from the network. */
internal fun cleanPackages(value: Any?): List<String> =
    (value as? List<*>).orEmpty().take(MAX_KIOSK_APPS)
        .filterIsInstance<String>().filter { it.length <= MAX_PACKAGE_NAME && PACKAGE_NAME.matches(it) }.distinct()
