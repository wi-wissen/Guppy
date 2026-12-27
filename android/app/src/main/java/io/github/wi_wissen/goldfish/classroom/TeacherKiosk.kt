package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.kiosk.ScreenRule
import io.github.wi_wissen.goldfish.store.DeviceSettings
import io.github.wi_wissen.goldfish.webapp.StartPages

/** "Nur bestimmte Apps" from the classroom: what a teacher can choose for this tablet, and what a choice stands for. */
object TeacherKiosk {
    /** The apps a teacher can choose, whether they are installed or not. */
    fun packages(settings: DeviceSettings): List<String> = with(settings.android) {
        kiosk.packages + apps.map { it.packageName } + (home?.items.orEmpty() + appSets.flatMap { it.items }).filterNot(StartPages::isAddress)
    }.distinct()

    /** Every bookmark, also one that opens in the browser otherwise: restricted to it, the tablet opens it in a window of its own. */
    fun offers(settings: DeviceSettings) = KioskOffers(
        home = settings.android.home?.items.orEmpty().isNotEmpty(),
        sets = settings.android.appSets.map { it.name },
        pages = StartPages.of(settings).map { KioskPage(it.url, it.name) },
        icons = true,
    )

    /** The packages and addresses [wanted] stands for. */
    fun entries(settings: DeviceSettings, wanted: Restriction): List<String> = when {
        wanted.home -> settings.android.home?.items.orEmpty()
        // The name has made its way through the network, where it loses what nobody can see.
        wanted.set.isNotEmpty() -> settings.android.appSets.find { visibleName(it.name) == wanted.set }?.items.orEmpty()
        else -> wanted.packages + wanted.addresses
    }

    /** What the teacher is told. Only a restriction that ends by itself comes from a person, the other one from android.json. */
    fun inForce(settings: DeviceSettings, rule: ScreenRule, isInstalled: (String) -> Boolean): Restriction {
        val kiosk = rule.kiosk?.takeIf { rule.kioskUntil != null } ?: return Restriction.NONE
        // The addresses as they are offered: a list may write one a little differently.
        val pages = StartPages.inKiosk(StartPages.of(settings), kiosk)
        return Restriction(kiosk.filter { !StartPages.isAddress(it) && isInstalled(it) }, pages.map { it.url }, rule.kioskSet, rule.kioskHome)
    }
}
