// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.SchoolKey

public class PupilConfig(
    /** DeviceConfig.name; the host certificate is for this name. */
    public val name: String,
    public val room: String,
    public val seat: String,
    internal val schoolKey: SchoolKey,
    internal val hostKey: DeviceKey,
    /** Changes with every start of the tablet, for example Settings.Global.BOOT_COUNT. */
    boot: String,
    public val features: Set<Feature> = Feature.ANDROID,
    kioskApps: List<KioskApp> = emptyList(),
    /** 0: a free one, for tests. */
    public val port: Int = ClassroomNetwork.PORT,
    /** Refuses connections from addresses that are not private. */
    public val lanOnly: Boolean = true,
) {
    internal val boot: String = boot.filter { it.isLetterOrDigit() }.take(12)

    /** What the teacher may choose for the kiosk. */
    public val kioskApps: List<KioskApp> = kioskApps
        .filter { it.packageName.length <= MAX_PACKAGE_NAME && PACKAGE_NAME.matches(it.packageName) }
        .distinctBy { it.packageName }.take(MAX_KIOSK_APPS)

    init {
        require(DEVICE_NAME.matches(name)) { "the device name must be room and number, as r204-07" }
        require(SHORT_NAME.matches(room) && SHORT_NAME.matches(seat)) { "room and number: a-z and 0-9" }
    }
}

public object ClassroomNetwork {
    public const val PORT: Int = 47100
    public const val SERVICE_TYPE: String = "_goldfish-classroom._tcp"
}
