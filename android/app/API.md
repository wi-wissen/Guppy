# `:app` – what other parts rely on

The interface to the installer is `docs/SETUP-PROTOCOL.md`.

## Update channel

The app looks for its own updates at `<base>/stable.json` or `<base>/testing.json`, chosen by `updates`
in `device.json`. `<base>` is the Gradle property `guppyUpdateBase`
(default `https://wi-wissen.github.io/Guppy/app`). A static file instead of the GitHub API, because
GitHub limits requests per address and a whole school shares one.

```json
{ "version_name": "0.1.0", "version_code": 1, "url": "https://…/guppy.apk", "sha256": "<64 hex digits>" }
```

`scripts/site_releases.py` writes these files. The app loads the APK only if `version_code` is higher than its own, checks the hash and installs it only
if the signature is the one it already has.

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
