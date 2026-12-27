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

## A teacher's tablet with an open class

Measured on battery with the real page and a device of Goldfish OS, before #117, one run per version **[M]**.

| | Android 11 | Android 16 |
| --- | --- | --- |
| Screen off | connected until idle, about 3 minutes | connected, also in deep idle, about 115 wakeups per minute with one device |
| Showing the own screen, screen off | went on, also in deep idle | the same |

What follows from it (#117):

- On battery a class rests about 10 minutes after the screen went off. Then all connections end; locks and blocks stay on the pupils'
  devices. On the charger there is no limit. When the screen goes on, every device is tried at once.
- **On Android 11 it ends after 3 to 4 minutes,** because Android cuts the network. That stays so on purpose: only a foreground service
  with a notification would hold it. Until the screen goes on again, a pupil's device that was restarted does not get its lock back.
- While the own screen is shown, it stays on. If somebody switches it off, the showing ends after one minute, also on the charger.

## The reset at midnight

In deep idle, Android 11 and 16 **[M]**: it runs to its end and the screen stays off. The app was also stopped right after the reset had
begun and went on when the screen went on, three times per version: the app of the day before was on none of the pictures, and the reset
was finished after 5 to 7 s. Not covered: a stop before the first app is emptied.

## Only a real tablet can show

1. The battery over a night: no teacher, a teacher's app left open, the internet blocked. Before and after a change.
2. A phone for a day in a bag, in the Wi-Fi of the school.
3. The time from the screen going on until the teacher is connected, with the Wi-Fi's own time.
4. The reset at midnight after hours of rest, off the charger.
5. One Samsung and one cheap tablet: does the maker's own battery saver end Guppy?

## Not tested yet

Uploads and installations during idle, notifications, the real desktop app, tablets set up with a QR code.
