# Android 17

Guppy cannot be tested on Android 17 (API 37) without a tablet yet. A finding of 27 December 2026, from trials in CI only. **Nothing here
says that Guppy works on Android 17, and nothing says that it does not.**

## Why

CI has no graphics card, so the emulator draws in software. The graphics part of the Android 17 images insists on a function the emulator
does not offer that way. As soon as a program reads back a drawn picture, it dies with

```
Assertion failed: !rcEnc->featureInfo()->hasReadColorBufferDma
```

Where it was seen:

| Program | When | Way around |
| --- | --- | --- |
| SurfaceFlinger | it samples the colours behind the navigation bar | `debug.sf.region_sampling_period_ns` and `debug.sf.region_sampling_timer_timeout_ns` set very high; idle, the image then ran 4 minutes without a crash |
| `system_server` | it stores the picture of an app for the overview (`TaskSnapshotPersister`) | none found |

The second one takes all of Android down whenever an app is left, which the tests do all the time. Pictures of the screen for the teacher
read the screen back as well, so they can be expected to fail for the same reason.

Tried without success: 4 to 8 GB of memory, the other software renderer (`swangle`), the emulator features `HasSharedSlotsHostMemoryAllocator`
off and `GLDirectMem` on, the emulator preview 37.4.5, the images `default` and `google_apis`.

## What the last run showed

`android/e2e/run.sh` on the image `default` 37.0, with sampling out of the way: 158 checks passed, 61 failed. Android restarted several times
in between, so **a failed check says nothing about Guppy**. These parts passed:

- installation over USB, device owner, the rights, all configuration files, the finish, the Wi-Fi of the school
- the reset on demand, and the one after a restart: files, app data and brightness
- after a restart: still device owner, configuration kept, accessibility service connected without a touch
- sign-in to a network drive, its files in the file dialog, a change stored on the drive
- the silent update of the app itself

Not shown: the lock page and lock task mode, the kiosk, the permission questions, pictures of the screen, the monitor.

## Again when

Google has a newer emulator or newer images of Android 17: run the emulator tests on them once, without the way around. A computer with a real
graphics card or a tablet with Android 17 would also do; neither has been tried.
