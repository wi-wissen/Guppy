# Sleeping tablets

What a pupil tablet does while its screen is off. Measured on 27 December 2026 with `main` (aca2c95) on emulators with Android 11 and 16, two
runs each. The teachers were OpenSSH clients with the retry times of the desktop app and of Guppy's teacher tablet.

| Mark | Meaning |
| --- | --- |
| **[M]** | measured in the emulator |
| **[C]** | read in Android's or Guppy's code, or in Android's documentation |
| **[?]** | a guess |

## What Android does

| | Android 11 | Android 16 |
| --- | --- | --- |
| Light idle, nothing forced | 3 to 4 minutes after the screen went off **[M]** | after 5 minutes **[M]** |
| Guppy's network in light and deep idle | cut at once **[M]** | stays **[M]** |
| Battery saver on, screen off | cut within about 20 s **[M]** | stays **[M]** |
| Accessibility service off | cut **[M]** | cut **[M]** |
| App killed in deep idle | back after 1 s **[M]** | back after 1 s **[M]** |

- From Android 12 on, the accessibility service passes its right to the network on to the app **[C]**. Android 12 to 15 were not measured.
- A foreground service, such as the one of the recording, and the internet block keep the network open on both versions **[M]**.
- App Standby leaves the device owner alone, even when it is forced **[M]**.
- The device owner cannot exempt itself from battery saving: that call needs a permission for apps of the system **[C]**. Guppy does not
  need the exemption.
- After waking, the tablet answers within 1 s. On Android 11 the desktop was connected again after 0.7 to 6 s, a teacher tablet after 1 to 26 s,
  because they only try now and then **[M]**. Locks and blocks set before stay in force **[M]**.

## How busy Guppy is with the screen off

One minute each, idle switched off, one run per version **[M]**. CPU time was at most 0.3 s per minute.

| State | Wakeups per minute, Android 16 | Android 11 |
| --- | --- | --- |
| no teacher | 12 | 10 |
| teacher connected, no pictures | 104 | 110 |
| teacher connected, internet blocked | 337 | 333 |
| teacher with the overview | 531 | 506 |
| large view open | 1122 | 1110 |

Guppy held no wake lock, but its multicast lock the whole time **[M]**. An emulator never really sleeps. On a real tablet the app's own
timers stop in sleep, while packets from the network wake it **[C]**. The multicast lock and the teacher's sign of life every 5 s are therefore
probably what costs most **[?]**.

## Only a real tablet can show

1. The battery over a night: no teacher, a teacher's app left open, the internet blocked. Before and after a change.
2. A phone for a day in a bag, in the Wi-Fi of the school.
3. The time from the screen going on until the teacher is connected, with the Wi-Fi's own time.
4. The reset at midnight after hours of rest, off the charger.
5. One Samsung and one cheap tablet: does the maker's own battery saver end Guppy?

## Not tested yet

A teacher tablet asleep, uploads and installations during idle, notifications, the real desktop app, tablets set up with a QR code.
