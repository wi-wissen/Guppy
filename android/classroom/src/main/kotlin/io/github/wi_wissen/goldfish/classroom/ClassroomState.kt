// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.Versions

/** What a teacher can switch for the room or for one device. */
public sealed interface RoomSwitch {
    /** "Bildschirme gesperrt" */
    public data object Lock : RoomSwitch

    public data class Blocked(val block: Block) : RoomSwitch

    public companion object {
        /** In the order of Goldfish OS. */
        public val ALL: List<RoomSwitch> = listOf(Lock) + Block.entries.map(::Blocked)
    }
}

internal val RoomSwitch.feature: Feature
    get() = when (this) {
        RoomSwitch.Lock -> Feature.LOCK
        is RoomSwitch.Blocked -> Feature.of(block)
    }

public class ClassroomSettings(
    internal val permission: TeacherPermission,
    /** The name of this tablet; never shown as a device. */
    public val ownName: String,
    /** The room that is selected first. */
    public val room: String,
    public val rooms: List<String> = emptyList(),
    public val webfilter: WebfilterSettings = WebfilterSettings.DEFAULT,
    /** What [ClassroomState.known] was the last time. */
    public val known: List<KnownDevice> = emptyList(),
)

/** A device this tablet has seen and can switch on (Wake-on-LAN); only Goldfish OS has such devices. */
public data class KnownDevice(val name: String, val room: String, val seat: String, val macs: List<String>)

public data class ClassroomState(
    val room: String,
    val rooms: List<String>,
    /** Sorted by seat. */
    val devices: List<ClassroomDevice> = emptyList(),
    val switches: Map<RoomSwitch, SwitchState> = emptyMap(),
    val webfilter: WebfilterSettings = WebfilterSettings.DEFAULT,
    /** The certificate has expired; everything is disconnected. */
    val permissionEnded: Boolean = false,
    /** Keep these for the next start. */
    val known: List<KnownDevice> = emptyList(),
)

/** [count]: null while all connected devices agree with the switch, else for "3 von 8". */
public data class SwitchState(val on: Boolean, val count: Count?) {
    public data class Count(val on: Int, val of: Int)
}

public enum class Connection {
    CONNECTING,
    CONNECTED,

    /** Tried again every few seconds. */
    UNREACHABLE,

    /** "Bereitschaft" */
    ASLEEP,

    /** Switched off or not in the network. */
    GONE,
}

public enum class Mark { NEW, RESTARTED }

public data class ClassroomDevice(
    val name: String,
    val room: String,
    val seat: String,
    val connection: Connection = Connection.CONNECTING,
    /** "android" or "goldfish" (also where the device says nothing). */
    val platform: String = "goldfish",
    /** Hide what is missing. */
    val features: Set<Feature> = Feature.LEGACY,
    val locked: Boolean = false,
    val blocks: Set<Block> = emptySet(),
    /** What it is restricted to. */
    val kiosk: Restriction = Restriction.NONE,
    val kioskApps: List<KioskApp> = emptyList(),
    val kioskOffers: KioskOffers = KioskOffers(),
    /** Why its blocks do not hold completely; empty: they do. */
    val gaps: Set<Gap> = emptySet(),
    val sign: Sign? = null,
    /** 1, 2, … in the order the signs came. */
    val signOrder: Int? = null,
    /** Signed in to "Meine Dateien". */
    val user: String = "",
    /** Empty for Goldfish OS. */
    val versions: Versions = Versions.NONE,
    val picture: PictureState = PictureState.STARTING,
    val thumbnail: Thumbnail? = null,
    /** The device shows the teacher's screen. */
    val shown: ShowMode? = null,
    /** Until [Classroom.openView] or [Classroom.clearMark]. */
    val mark: Mark? = null,
    /** It is off and can be switched on. */
    val canWake: Boolean = false,
)

/** WebP, PNG or JPEG; the size comes from the header and has been checked. */
public class Thumbnail internal constructor(public val bytes: ByteArray, public val width: Int, public val height: Int) {
    internal companion object {
        private const val MAX_SIDE = 4096

        fun read(bytes: ByteArray): Thumbnail? = ImageHeader.read(bytes)
            ?.takeIf { it.width <= MAX_SIDE && it.height <= MAX_SIDE }?.let { Thumbnail(bytes, it.width, it.height) }
    }
}

/** For a message ("Toast") or a notification. */
public sealed interface ClassroomEvent {
    public data class DeviceAdded(val name: String) : ClassroomEvent
    public data class DeviceRestarted(val name: String) : ClassroomEvent
    public data class SignRaised(val name: String, val seat: String, val sign: Sign) : ClassroomEvent

    /** The device came back and got these again: "wieder gesperrt". [kiosk]: also its restriction. */
    public data class Reapplied(val name: String, val switches: List<RoomSwitch>, val kiosk: Boolean = false) : ClassroomEvent

    /** Its blocks do not hold completely, since now. */
    public data class Incomplete(val name: String, val gaps: Set<Gap>) : ClassroomEvent

    /** Firefox ran without the web filter and was closed. */
    public data class WebfilterEvaded(val name: String) : ClassroomEvent
}

/** Numbers by value, then the rest by text (seat_key of Goldfish OS). */
internal val SEAT_ORDER: Comparator<ClassroomDevice> =
    compareBy<ClassroomDevice>({ it.seat.filter(Char::isDigit).take(18).toLongOrNull() ?: Long.MAX_VALUE }, { it.seat }, { it.name })
