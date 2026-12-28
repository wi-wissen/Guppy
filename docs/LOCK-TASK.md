# A tablet with nothing but the QR code

What Android lets a device owner do alone: without the accessibility service, without access to notifications, without a
cable. Tried on 2026-12-28 on emulators with Android 11 and 16 (Google APIs, tablet) with a small app that has no other
right. Nothing here has been seen on a real tablet, and makers change the status bar.

**[T]** tried, **[R]** only read in the documentation or the source of Android 11.

## Decided by the maintainer, 2026-12-28

- **No permanent lock task.** Guppy is the start screen and does not show Android's settings; that is how pupils are kept
  out of them. Later the same day: the bar, its notifications and quick settings are Guppy's own, see "The own bar".
- Lock task only for a time: the lock page, "only certain apps" and exams.
- Guppy closes the ways that lead past the start screen into Android's settings: on Android 11 to 14 the settings app is
  suspended, on Android 15 and 16 a page of it is led away from as soon as it is in front, see below.
- Watching works without the accessibility service, see below. Remote control and the picture of a monitor need it.
- **Android's settings app is never hidden or disabled, on no version.** Android 11 to 15 did not finish starting after
  that (5 minutes each); Android 16 did **[T]**. Suspending it on Android 11 to 14 is harmless.

What follows is what was found, also about the way that was not taken.

## Lock task

With `HOME | OVERVIEW | NOTIFICATIONS | SYSTEM_INFO | GLOBAL_ACTIONS`. With `BLOCK_ACTIVITY_START_IN_TASK` as well,
`com.android.systemui` has to be on the list, otherwise no recording starts **[T]**.

| | Android 11 | Android 16 |
|---|---|---|
| Shade with notifications | opens **[T]** | opens **[T]** |
| Quick settings | never **[T]** | never **[T]** |
| Settings pages opened by an app, without `BLOCK_ACTIVITY_START_IN_TASK` | open **[T]** | most open **[T]** |
| the same with it | refused **[T]** | refused **[T]** |
| Permission question, file picker, share sheet, helpers on the list | work **[T]** | work **[T]** |
| Choice of photos, print page | no such choice; print page did not appear **[T]** | work **[T]** |
| Recent apps | open, home leads back **[T]** | the same **[T]** |
| Notification of an app that is not on the list | shown; a tap leads to the start page **[T]** | the same **[T]** |

A web link needs a browser on the list. Not known yet: the camera out of another app, split screen, the power menu on
Android 16.

## The own bar

Measured on 2026-12-28 with a small app that is only the device owner, tablet emulators, the same on Android 11 and 16 **[T]**:

- `setStatusBarDisabled` really closes Android's bar without lock task: neither a swipe nor a command opens notifications or quick
  settings, on the start screen, in apps and in full screen. Clock, Wi-Fi and battery stay. Android then shows no notifications
  at all, neither as icons nor as cards.
- A page that hides the bar as apps in full screen do gets the whole swipe from the edge, without the accessibility service.
  Android's bar shows through for about 2.4 seconds after the finger is gone, and nothing was found to send it away sooner; a tap on the
  bar opens the same without it. Marking the edge as "no gestures" changes nothing.
- A window above other apps can be drawn inside Android's bar. Without the accessibility service its touches there are lost, to us
  and to the app; from just below the bar on they arrive. So the marks stand in the bar and the tab hangs below it. How well
  a finger hits its 20 dp is not known, the emulator taps exactly.
- Such a window is told when the app in front goes to full screen. What opens above an app does not pause it.
- Android hides such windows above its questions for permissions.

- **Android 16, for an admin only:** once somebody has swiped over the closed bar in an app, Android's shade does not open any more, although
  Android says that it is allowed again. Seen in every try; without such a swipe it opens. The start screen, the lock page, a kiosk,
  turning the tablet and a minute of waiting change nothing, a sleep brought back only the quick settings; a restart was not tried.
  The settings themselves open. On Android 11 the shade opens every time.

Not measured: the bars of makers, phones, a monitor.

## Android's open bar without lock task

The way that was taken before, and what still holds in further accounts and while an admin has opened the settings. With all restrictions of `SettingsGuard` and more, and the settings suspended on Android 11 to 14 **[T]**. Not measured:
single tiles, what can be changed on an open page, and the bars of makers.

| | 11 | 12 to 14 | 15, 16 |
|---|---|---|---|
| Wi-Fi tile | switches off; the owner can switch it on again | stays on | stays on |
| Bluetooth tile | switches off; the owner can switch it on again | the same | opens a panel with the switch |
| Airplane mode | refused | refused | refused |
| Do not disturb | refused | refused | 15 refused, 16 opens a panel |
| Rotation | switches | switches | switches |
| Tiles held down | refused | refused | open pages of the settings |
| Links from apps into the settings | refused | refused | open |
| Pages for default apps and the start screen, opened by an app | open | open | open |

## Led away from the settings, Android 15 and 16

The accessibility service does it where it runs. Without it Guppy looks ten times a second which page is in front
(`SettingsWatch`, what it reads and what not: [RIGHTS.md](RIGHTS.md)) and puts the start screen above a page of the
settings. Measured with the small app, 20 tries for each way **[T]**:

- Links from an app, the recent apps, and while the bar was still open tiles held down and the gear, "default apps", "start screen", "privacy": noticed after
  0.03 to 0.09 seconds in the middle, at most 0.24. The start screen is back after 0.2 to 0.7 seconds, at most 1.1.
- Six taps on a switch from the first moment on: one of twenty got through, for example the dark theme. What matters is
  refused by Android itself: Wi-Fi, airplane mode, language, date, location.
- Questions for permissions, the file picker, the share sheet and the choice of photos stay.
- 50 to 70 milliseconds of processor time a minute. With a dark screen it does not look.
- A window of our own that Android hides above such pages gives no sign of it, so that cannot replace the looking.

**What the reset puts back**, if a pupil has changed it (`KeptSettings` and the steps of the reset):

| | set up by QR code | set up over USB |
|---|---|---|
| Text size, screen timeout, rotation, brightness, volume, 12 or 24 hours, sounds and vibration of the keys, do not disturb, wallpaper, screen lock | yes | yes |
| Dark theme, night light, keyboards and voice typing, colours, contrast, magnification, screen reader and other aids | **no**, Android gives the owner no way | yes |
| Display size | **no** | **no** |

From Android 14 on an app may no longer read which of the keyboards that came with the device are switched off, nor the subtypes of a
keyboard (its languages). The list of keyboards is put back, the languages of one that was missing are then Android's own choice.

Not put back either: Bluetooth devices a pupil has paired.

## Notifications without access to them

- Android 13 and later: `POST_NOTIFICATIONS` denied by the owner; also the notification of a foreground service goes, its
  work continues **[T]** on 16. Parts of Android itself keep the right.
- Android 11 and 12: no filter for single apps. The app-op changes nothing **[T]** on 11.

## Locks as icons in the bar

Not used any more: they are not shown while the bar is closed. Ongoing notifications. Four icons fit, then a dot stands for the rest, those of other apps included. Each needs a group
of its own, otherwise Android 16 merges them. A pupil cannot swipe them away. After a restart they must be posted again.
**[T]**

## Tiles of the quick settings

Not used any more. Only without lock task. On Android 11 to 14 `sysui_qs_tiles` can be written with `WRITE_SECURE_SETTINGS` (cable). On 11 it
held over a restart, and a pupil could edit it. Android 15 and 16 keep their own list; `cmd statusbar set-tiles` only adds. **[T]**

## Watching without the accessibility service

- The owner gives itself the app-ops `project_media` and `system_alert_window`. The recording starts without a question,
  the note stands above every app, and all of it comes back after a restart **[T]**.
- Android hides the windows of apps above permission questions and its settings, Android 16 above the file picker too; the
  open shade covers them **[T]**. The recording goes on, so Guppy looks for the note in every picture and sends a sentence
  instead while it is not there.
- Android 16 has a red sign of its own in the bar, with which a pupil can stop the recording **[T]**. It starts again.
- A monitor with a picture of its own is only seen by teachers while the accessibility service runs.
