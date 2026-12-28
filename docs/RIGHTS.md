# Which further rights would help Guppy?

An audit of 27 December 2026. It changes nothing in the app. Two things are accepted by the maintainer: one more guided switch in the QR setup and
one more command over USB. Rule: a right has to **replace a detour or close a gap that has a name**, and none may let
Guppy read more of pupils than today.

| Mark | Meaning |
| --- | --- |
| **[M]** | measured on an emulator with a small app that is only the device owner (`trial/rights` on the branch `claude/setup-trial-rights`) |
| **[C]** | read in Android's code: Android 11 (SDK sources 30) and Android 16 (AOSP as of March 2025) |
| **[?]** | a guess |

## Result

1. **Most of what was asked for needs no further right.** As device owner Guppy may already turn on "do not disturb", mute the tablet (still to be heard on a real one) and pause music.
2. **Worth having: the access to notifications**, already decided. The installer can switch it on over USB with one command; with a QR code a person does it.
3. **Magnification stays as it is.** The way through the accessibility service was tried and is no substitute, see below.
4. **Keep `WRITE_SECURE_SETTINGS` for USB,** but build nothing new on it: a QR tablet can never have it.
5. **Everything else: no.**

## The rights one by one

"Owner" = Guppy takes it itself as device owner. "Hand" = a switch a person turns on.

| Right | How | What it would give | Risk | Recommendation |
| --- | --- | --- | --- | --- |
| Do not disturb | **nothing to do**: the device owner has it **[C]** **[M]**; only the permission `ACCESS_NOTIFICATION_POLICY` in the manifest | silence for notifications and calls, for example during a test | an alarm or a timer of a pupil may stay silent, depending on the level | only when the classroom gets such a command |
| Mute the tablet | **nothing to do**: `setMasterVolumeMuted`, a public call for device owners **[C]**, Android then reports "muted" **[M]**. **Not heard yet**, see "Limits" | "silence" from the classroom that holds: Android also sets a rule against unmuting | also silences TalkBack; has to be lifted at the end of the lesson, with a restart and in the reset | **yes, as the way to a "silence" command**, once it has been heard on a tablet |
| Pause running media | **nothing to do**: the media key "pause", which any app may send **[M]**. It reaches the app that played last | "pause" from the classroom | works only for apps with a media session. A web page or a game may go on; muting does not depend on the app | **yes**, together with muting |
| Access to notifications | USB: `cmd notification allow_listener` **[M]**. QR: hand. The owner cannot do it itself, and writing the setting has no effect **[M]** | what #52 lost: downloads, LocalSend, a finished timer. Also the *list* of running media with a pause button for each | **Guppy could read every notification.** So: show them, never store, log or send them | **yes, decided.** The media list comes with it |
| `WRITE_SECURE_SETTINGS` | USB only: `pm grant`. The owner cannot give it to itself (measured for #50) | switching the accessibility service on again; magnification; hiding Android's full-screen notice | can change nearly every setting | **keep for USB**, nothing new on it |
| Dark theme for all apps | open, track D is measuring it | Android's own dark theme | – | wait for D |
| Text size | owner: `WRITE_SETTINGS` (#50) | done | – | done |
| Display size | `WRITE_SECURE_SETTINGS` and an interface that is not public **[C]** | everything larger, not only text | layouts break; USB only | **no**; text size and magnification cover it |
| Magnification | `WRITE_SECURE_SETTINGS`, so USB only. The other way, the accessibility service with `canControlMagnification`, was tried **[M]** | the same aid on QR tablets | see "Magnification" below | **no change** |
| Draw above other apps (`SYSTEM_ALERT_WINDOW`) | owner, app-op **[M]** | "Fernansicht aktiv", the restart notice, the teacher's window, and Guppy's own bar above other apps, all without the accessibility service | Android hides such windows above some of its own pages: no picture leaves the tablet then, see [LOCK-TASK.md](LOCK-TASK.md) | **taken** (2026-12-28), used while the service is off |
| Usage access (`PACKAGE_USAGE_STATS`) | owner, app-op **[M]** | the page in front on Android 15 and newer, to lead pupils away from Android's settings without the accessibility service | Android would also tell which app was used when: **a record of what pupils do** | **taken** (2026-12-28) in this form only: Guppy reads nothing but the page in front, only while the screen is on in a pupil's session on Android 15 and newer and the accessibility service is off, compares it with the list of settings pages, keeps nothing, writes nothing to a file or the log and sends nothing; neither a teacher nor a server gets to know it. `SettingsWatchTest` checks that nothing is kept |
| Exact alarms | in the manifest: `USE_EXACT_ALARM` from Android 13 on **[M]**, `SCHEDULE_EXACT_ALARM` before | the new day at midnight | Google Play allows it only to some kinds of apps; Guppy is not there | **done** in `claude/app-new-day` |
| Exemption from battery saving | USB: `dumpsys deviceidle whitelist +…`; otherwise one question. The owner is not exempt by itself **[M]** | a connection to the classroom while the tablet lies still with the screen off for a long time | battery | **not now.** Nobody has named the gap. Measure it on a real tablet first |
| `MANAGE_MEDIA` | owner, app-op (Android 12 and later) | deleting photos without a question | – | **no**: the access to all files already covers it |
| The same for the gallery of the standard list | owner, app-op `MANAGE_MEDIA`; on Android 11, which does not have it, `MANAGE_EXTERNAL_STORAGE` | it does not ask every pupil for the access to all files after each reset | on Android 11 it reaches all files of the shared storage, which a reset empties | **taken** (2026-12-28), only for the app of Fossify's own signer |
| `READ_PHONE_STATE` | owner grants it | the serial number, so that a tablet finds its number (#55) | on Android 11 and 12 it stays after its use | **only in #55**, if Google agrees |
| Wake the screen (`TURN_SCREEN_ON`) | app-op (Android 13 and later) | wake tablets from the classroom | – | **no**: nobody has asked for it |
| `READ_LOGS`, `DUMP` | USB | – | reads what other apps write | **no**, excluded |

## What the detours of today would gain

| Detour | A right that replaces it? |
| --- | --- |
| **#49** leads pupils away from Android's settings with the accessibility service (Android 15 and later) | Without the service `SettingsWatch` does it: it sees the page in front and puts the start screen above it. Android refuses there to suspend the settings, also for a device owner |
| **#49** recognises the pages of the app for permissions by their titles | **None.** Android hides the content from accessibility services since Android 14 |
| **#49** switches the Wi-Fi on again after every reset and whenever the screen goes on | **None needed.** From Android 13 on a rule keeps pupils away; the detour remains for Android 11 and 12 |
| **#49** resets text size and magnification | Text size: `WRITE_SETTINGS`, done. Magnification: none |
| **#52** closes Android's quick settings *and with them the notifications* | **Access to notifications**: Guppy shows them itself |
| **#52** on Android 16 the quick settings stay closed for an admin until the screen has been off | **None.** The permission for the status bar is only for apps of the system **[C]** |
| **#55** needs a permission for the serial number and gives it back after use | **None better.** `Build.getSerial()` asks for it also from a device owner |

## Where USB and QR tablets differ

| | USB | QR |
| --- | --- | --- |
| Accessibility service, access to notifications | the installer or the app switches them on | a person does, at any time in the device setup; the tablet works without |
| Accessibility service lost later | Guppy switches it on again | start screen and teacher see it, an admin turns it on |
| Access to notifications lost later | needs a person as well: the command works only over USB | needs a person |
| Magnification | works | **does not**; text size does |
| Android's notice at the first full screen | hidden | appears once, until somebody taps it **[?]** |
| Everything in the table above under "nothing to do" or "owner" | works | works |

A service can hardly get lost on a pupil tablet: the settings are closed for pupils, and nobody can stop Guppy from there.

## When Android refuses a switch: "App was denied access"

Since Android 13, Android refuses such switches to an app that came as a downloaded file ("restricted settings"). Track F measured on 27 December
2026 **[M]**:

- After an installation the way the QR assistant does it (imitated), the switch for notifications is not refused on Android 11 and 16.
- On Android 16 an app that was refused once stays refused, even when it is installed again over the old one without that mark.

So a tablet on which somebody first installed Guppy by hand from the browser may refuse the switches. The safe way out is to reset the tablet and to set it up
with the QR code or the cable. Whether uninstalling is enough was not measured. Android keeps the refusal in the app-op `ACCESS_RESTRICTED_SETTINGS`; whether the
device owner or `cmd appops` over USB may lift it was not tried either **[?]**.

## Magnification through the accessibility service

Tried on 27 December 2026 with a small app, one run each **[M]**:

- **Android 11:** the service can enlarge the screen, but the next page already shows everything at its normal size again: Android resets it at every
  change of the page **[C]**. A pupil would have to enlarge again after each tap.
- **Android 16:** `setScale` answered "done", and nothing was enlarged. The cause is not known; the newer call
  `setMagnificationConfig` was not tried.
- Tapping three times, as Android's own magnification offers it, would not come with it: Android switches that on only with the setting **[C]**.

## Next steps, if the maintainer agrees

1. **Classroom:** "silence" (mute) and "pause" as commands. The protocol comes first, in `goldfish-os`; the tablet needs no new right.
2. **Installer:** `cmd notification allow_listener` as soon as the service exists.

## Limits of the measurement

Android 11 and 16 with the same results. Emulators with Google's images, no real tablet. Manufacturers may refuse single app-ops. **Whether the tablet is really silent is not
measured:** the emulators have no sound. Android's audio service reported "muted" on both versions, its sound mixer said "off" in the same moment; the
muting may happen in the sound driver, which would explain that **[?]**. The music app itself plays on, unheard. It has to be heard on a real tablet
before anybody relies on it.
