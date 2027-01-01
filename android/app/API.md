# `:app` – what other parts rely on

The interface to the installer is `docs/SETUP-PROTOCOL.md`.

## Update channel

The app looks for its own updates at `<base>/stable.json` or `<base>/testing.json`, chosen by `updates`
in `device.json`. `<base>` is the Gradle property `guppyUpdateBase`
(default `https://guppy.wi7.net/app`). A static file instead of the GitHub API, because
GitHub limits requests per address and a whole school shares one.

```json
{ "version_name": "0.1.0", "version_code": 17131, "url": "https://…/guppy.apk", "sha256": "<64 hex digits>" }
```

`scripts/site_releases.py` writes these files. As long as there is no stable version, `stable.json` names the testing one ([RELEASING.md](../../docs/RELEASING.md)). The app loads the APK only if `version_code` is higher than its own, checks the hash and installs it only
if the signature is the one it already has.

## Apps by way of the school

With a pairing the updater asks the caches of the school first (`apps.SchoolDownloads`), then the internet. If the result is
anything but good and something came from a cache, it does everything once more without. An app from F-Droid without `signer`
that is not installed yet is compared with the signature block on f-droid.org (`apps.SigningBlock`); without internet it
waits. The source `server` is an app the school has uploaded to its server: an APK or a ZIP file with the parts of one app (`.apks`,
`.xapk`, `.apkm`), always served as `PACKAGE.apk`. The tablet looks into the file, not at its name.

A file from 32 MB on that broke off goes on where it stopped, also after a restart, if the server knows ranges and still has the
same file (strong `ETag`); by way of a cache it begins anew. Before a file is loaded, twice its size plus 200 MB must be free,
otherwise the app is left out (`AppResult.NO_SPACE`). Apps of the standard list marked `large` (none yet) have an updater of
their own (`AppGraph.largeUpdater`): it begins when the others are done, a reset does not wait while it loads, and it installs
only when no reset runs. At a start it loads only a missing app and only in a network that costs nothing; new versions come at
night or when an admin looks for updates.

An app of the standard list may also come from a release at GitHub whose file names carry the version
(`AppSource.GitHubRelease`, only inside Guppy, no app uses it yet). `apps.GitHubReleases` asks where the page `releases/latest`
leads to, always GitHub itself and not a cache, and without GitHub's API. The file then comes by way of the caches like any
other. Such an app needs the signer in Guppy's list. A tag that is no plain version, a nightly and another host count as "not
found".

`apps.AppArchive` reads such a file and trusts nothing in it: names are never used as paths, sizes are counted while reading, all
parts must be of the same app, version and signer. It chooses base and parts for this tablet; Android checks them again when it
installs them. `apps.HandInstall` does the same for a file an admin has chosen in "Geräte-Einrichtung", and the reset keeps that app
(`LocalState.handInstalled`). A file with extra files (OBB) is refused: `docs/WORK-PLAN.md`, open list, says why.
`android/e2e/archives.py` tests it with apps it builds itself.

`android.json` can come from the school server. It decides about apps and kiosk; `factory_reset_accounts`
stays as the setup left it unless the server's file names it. An app Guppy has installed and that is no longer listed is
removed with the next reset (`apps.DroppedApps`). Without a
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
| `webapp.WebAppWindows` | the windows of websites: opens them, closes them, deletes their data |

## Websites in windows of their own

A bookmark opens in `WebAppActivity`, one window for each website, with Android's WebView. A custom tab or an
installed PWA of Chrome would not keep anybody on the website. On a teacher tablet it opens in the browser, unless
`android.json` says `"open": "window"`.

The window has no controls. Android's back gesture leads through the pages and at the first one to the start screen.
Pulling down where the page does not scroll loads it again (or F5). The status bar has the website's `theme-color`; while the
first page loads, icon and name are shown.

**What opens** (`SiteRules`): pages of the bookmark's host and of the `hosts` in `android.json`, each with its
subdomains; `www.` counts as the website itself. Everything else shows a note: links, redirects, scripts, new windows,
forms, `intent:` and other schemes.

- **Pictures, scripts, styles and data** load from anywhere. Websites get them from other servers, and blocking them
  would break nearly every one.
- **Frames**: the page may show any frame, such as a video or a captcha. A tap inside a frame of another website opens
  only listed websites, otherwise the frame would be a small browser.
- Android asks about a page in three places, and none sees everything: before a navigation (not for POST), at the
  request (not after a redirect), when a page starts. All three ask `SiteRules`. A form whose redirect (307) leads to
  another website can reach that server; the window leaves the page at once.
- No access to files and content of the tablet, no JavaScript interface, no mixed content, Safe Browsing on. An
  invalid certificate is never passed over.

**The process `:web`** holds the windows and WebView, apart from the device owner's part. The reset closes the windows,
ends the process and deletes its folders. If something is left, the tablet stays closed, as with files. Signing
out of "Meine Dateien" deletes them too.

**Web filter**: the lists for Chrome also go into the managed configuration of this app, as `com.android.browser:URLBlocklist`
and `…URLAllowlist`. The windows check pages and frames against them at once. A newer WebView obeys them by itself as
well (seen with 133, not with 83). **Internet block**: a VPN for all apps, so it holds here without more.

**Downloads** go to "Downloads", with the cookies of the server that asked for them and of no other. **Uploads** use Android's
file dialog, which also shows the drives.

**Icons** come once from the website's manifest or touch icon and are decoded in a process without rights
(`IconDecoder`, at most 700 KB and 4096 pixels). The order: the manifest's maskable icon, its others, the
touch icon, the small ones. Without one the start screen shows a letter on the website's colour. They stay after a reset.

What does not work, so that `"open": "browser"` is better: signing in with Google (Google refuses WebView), passkeys,
printing, web push, PDFs inside a page (downloaded instead), files a page makes itself (`blob:`) and downloads that answer
a form. Camera, microphone and location are refused on purpose: Guppy manages the tablet and holds no such rights. A photo is taken with the camera app and then
chosen. For camera, microphone, Google and `blob:` the window says so and offers the browser, but not in the kiosk; about
printing, passkeys and web push Android tells an app nothing.

**An old WebView**: Guppy's own rules hold with any version (tested with 83, of 2020). Websites and their security need a
recent one, so the device test shows the version and wants 120 or newer. While Android updates it, or if it is missing, the
window says that websites cannot be shown.

## Standard apps

`apps/StandardApps.kt` is the only list: address, signer, settings, rights, what each opens, and the apps it replaces
(`android/config/API.md` says what the school writes). `ConfigStore.settings()` puts it together with `android.json`, so
`settings.android.apps` always holds every app of the tablet. `admin/StandardAppRules.kt` puts it into force after every change of
the configuration or the kiosk and after every installation, but never during a reset. In a kiosk a standard app that is not
on the list opens nothing by default: Android would prefer it to the one that is. If another app starts it all the same,
the accessibility service closes it (`FileGuard.strangers`).

## The bar at the top

- `AndroidBar` (`admin`) closes Android's: `isClosed` says that nobody can pull it down, and only then Guppy shows its own. It follows
  `SettingsGuard.close()` and `open()`, on every tablet.
- The start screen hides Android's bar and draws `StartBar`. `AppGraph.startBar` is true while it is in front.
- Above other apps `TopPanel` puts windows of its own, one per `Overlays`: "Guppy marks" in Android's bar, and with the accessibility
  service "Guppy top" over it, which hears every pull, or without it "Guppy tab" below it. They are there while Android's bar is to be seen.
- Both open the same `TopSheet`: notifications, quick settings, or both. `AppGraph.openPanel()` opens it wherever somebody is.
- "Fernansicht aktiv" stays a window of `ClassroomOverlay`, also on the start screen, whose bar leaves the middle free. When a sheet opens,
  the note is put above it again (`noteToFront`): no picture leaves the tablet while it cannot be read.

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
  screen in full or a reset. A sign-out and a reset remove everything, also at Android. Teacher tablets show the same.
- Android's levels: "default" and "high" bring a card and a sound, "low" only a place in the list, "min" nothing.
  A button that wants a written answer is left out; the app itself has a field for it.
- From Android 13 on every other app loses the right to notify, except those that can set an alarm or a timer.
