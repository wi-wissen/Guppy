# A tablet with nothing but the QR code

What Android lets a device owner do alone: without the accessibility service, without access to notifications, without a
cable. Tried on 2026-12-28 on emulators with Android 11 and 16 (Google APIs, tablet) with a small app that has no other
right. Nothing here has been seen on a real tablet, and makers change the status bar.

**[T]** tried, **[R]** only read in the documentation or the source of Android 11.

## Decided

- Pupils work in a permanent lock task with `HOME | OVERVIEW | NOTIFICATIONS | SYSTEM_INFO | GLOBAL_ACTIONS` and
  `BLOCK_ACTIVITY_START_IN_TASK`. On its list: the apps of the school, Android's helpers (permissions, documents, share
  sheet, printing, choice of photos) and `com.android.systemui`, without which no recording starts.
- Android's own bar and shade, no quick settings.
- The accessibility service (remote control, pictures of a monitor) and the access to notifications are extras.
- **Nothing hides Android's settings app.** On Android 11 a tablet did not finish starting after that (5 minutes) **[T]**.

## Lock task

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

## The open bar without lock task: not used

Android 11, settings suspended: a tap still switches Wi-Fi, Bluetooth and the rotation. Android 16 refuses to suspend the
settings; tiles held down lead into them. **[T]**

## Notifications without access to them

- Android 13 and later: `POST_NOTIFICATIONS` denied by the owner; also the notification of a foreground service goes, its
  work continues **[T]** on 16. Parts of Android itself keep the right.
- Android 11 and 12: all or none. The app-op changes nothing **[T]** on 11.

## Locks as icons in the bar

Ongoing notifications. Four icons fit, then a dot stands for the rest, those of other apps included. Each needs a group
of its own, otherwise Android 16 merges them. A pupil cannot swipe them away. After a restart they must be posted again.
**[T]**

## Tiles of the quick settings: not used

Only without lock task. On Android 11 `sysui_qs_tiles` can be written with `WRITE_SECURE_SETTINGS` (cable) and holds over
a restart, but a pupil can edit it. Android 16 writes its own list back at once; `cmd statusbar set-tiles` only adds. **[T]**

## Watching without the accessibility service

- The owner gives itself the app-ops `project_media` and `system_alert_window`. The recording starts without a question,
  the note stands above every app, and all of it comes back after a restart **[T]**.
- Android hides the windows of apps above permission questions and its settings, Android 16 above the file picker too; the
  open shade covers them **[T]**. The recording goes on, so Guppy looks for the note in every picture and sends a sentence
  instead while it is not there.
- Android 16 has a red sign of its own in the bar, with which a pupil can stop the recording **[T]**. It starts again.
- A monitor with a picture of its own is only seen by teachers while the accessibility service runs.
