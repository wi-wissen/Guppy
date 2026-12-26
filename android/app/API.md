# `:app` – what other parts rely on

The interface to the installer is `docs/SETUP-PROTOCOL.md`.

## Updates of the app itself

The app reads `<base>/releases.json`, which `scripts/site_releases.py` puts on the site of the installer, takes
the entry `stable` or `testing` (chosen by `updates` in `device.json`) and loads the file next to it. `<base>`
is the Gradle property `guppyUpdateBase`. A static file instead of the GitHub API, because GitHub limits
requests per address and a whole school shares one. The version code follows from the version name as in
`scripts/release_version.py`. The hash must match, and Android accepts only the signature the app already has.

## Emulator test

`android/e2e/run.sh` needs two **debug** builds with version code 1 and 2: it uses `.E2eReceiver`, which exists
only in the debug build and only answers the ADB shell.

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
