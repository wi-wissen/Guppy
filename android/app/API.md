# `:app` – what other parts rely on

The interface to the installer is `docs/SETUP-PROTOCOL.md`.

## Update channel

The app looks for its own updates at `<base>/stable.json` or `<base>/testing.json`, chosen by `updates`
in `device.json`. The Gradle property `guppyUpdateBase` names the bases, separated by spaces:
`https://guppy.wi7.net/app`, then `https://wi-wissen.github.io/Guppy/app`. The next one is asked if one is out of reach or has
no such file, or something else than this. So a tablet finds its updates after a change of domain too, as long as GitHub leads
the second address to the new one. Redirects are followed over https only. Whoever has the old domain then cannot give the tablet
another app: the signature decides. A static file instead of the GitHub API, because
GitHub limits requests per address and a whole school shares one.

```json
{ "version_name": "0.1.0", "version_code": 1, "url": "https://…/guppy.apk", "sha256": "<64 hex digits>" }
```

`scripts/site_releases.py` writes these files. The app loads the APK only if `version_code` is higher than its own, checks the hash and installs it only
if the signature is the one it already has.

## Apps by way of the school

With a pairing the updater asks the caches of the school first (`apps.SchoolDownloads`), then the internet. If the result is
anything but good and something came from a cache, it does everything once more without. An app from F-Droid without `signer`
that is not installed yet is compared with the signature block on f-droid.org (`apps.SigningBlock`); without internet it
waits. The source `server` is an APK the school has uploaded to its server.

`android.json` can come from the school server. It decides about apps and kiosk; `factory_reset_accounts` and `desktop_mode`
stay as the setup left them unless the server's file names them. An app Guppy has installed and that is no longer listed is
removed with the next reset, or after the next restart of a tablet that is not emptied (`apps.DroppedApps`). Without a
readable `android.json` that has the key `apps` nothing is removed, and never an app of the kiosk. `android/e2e/school_apps.py` tests all this against the original code of goldfish-os.

## Emulator test

`android/e2e/run.sh` needs two builds with version code 1 and 2 of the build type `e2e`
(`./gradlew :app:assembleE2e`, `app/build/outputs/apk/e2e/app-e2e.apk`): shrunk like the release and signed with the
debug key. `debug` works too. Only these two contain `.E2eReceiver`, and it answers only the ADB shell.

## Where the parts are

`AppGraph` builds everything once per process (`context.graph`).

| Part | Task |
| --- | --- |
| `admin.DeviceControl` | the only place that calls Android with the rights of the device owner |
| `admin.PolicyManager` | protections, applied again at every start of the app |
| `reset.ResetController` | empties the tablet at every start and on demand |
| `kiosk.KioskController` | kiosk, lock page and cover (`screen`: what is allowed now) |
| `apps.AppUpdater` | listed apps and the app itself |
| `store.ConfigStore` | the configuration in force, encrypted |
| `capture.ScreenCapture` | recording of the screen |

## Notifications

`notices/NoticeListener` is Android's way to read the notifications of other apps. It works only after somebody has allowed
it: `cmd notification allow_listener io.github.wi_wissen.goldfish/.notices.NoticeListener` over USB, or the switch on
Android's page (`ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS`). A device owner cannot allow it by itself.

- `NoticeListener.isAccessGranted(context)`: is the switch on? `NoticeListener.instance`: not null while Android has the
  service connected. That may end for a moment, for example with an update, so ask the first one for a missing right.
- `AppGraph.notices` holds what is shown: `card` for some seconds above every app, `list` for the rest of the session.
  Contents are only in the memory, never in the log, a file or the classroom protocol. The teacher sees the card if it is
  on the screen that is being watched, as everything else.
- Only apps with `"notifications": true`, and in the kiosk only its apps. No card over the lock page, the teacher's
  screen in full or a reset. A sign-out and a reset remove everything, also at Android. Teacher tablets show nothing here.
- Android's levels: "default" and "high" bring a card and a sound, "low" only a place in the list, "min" nothing.
  A button that wants a written answer is left out; the app itself has a field for it.
- From Android 13 on every other app loses the right to notify, except those that can set an alarm or a timer.
