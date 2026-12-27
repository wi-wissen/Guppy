# Guppy

Goldfish for Android tablets. Guppy turns tablets into shared devices of a school: after every restart they
are tidy again. It reads the same configuration files as [Goldfish OS](https://goldfish-os.de/), and both are
being built to work together in one classroom.

> **Status: preview.** Tested on simulated tablets and emulators only, not yet on a real one. There is no
> release. [docs/STATUS.md](docs/STATUS.md) says where the project stands.

- **Forgets everything.** One shared guest account; downloads, photos, browser history and app data are gone
  after a restart.
- **Works alone.** Rules, apps and Wi-Fi are on the tablet. A school server is never required.
- **Set up in the browser.** Plug in the USB cable, choose the files, click once. Chrome or Edge is enough.

## Requirements

Tablets with Android 11 or later, a computer with Chrome or
Edge (or an Android device with Chrome), and a USB cable that carries data.

## Setting up a tablet

1. Reset the tablet and finish the assistant without a Google account.
2. Turn on USB debugging and connect the tablet.
3. Open the [web installer](https://guppy.wi7.net/install/), choose the configuration files, enter room and number, click "Set up".

The files are those of Goldfish OS (`device.json`, `admin.json`, `network.json`, `classroom.json`,
`netdrives.json`, `desktop.json`, `server.json`), made with its
[configuration editor](https://goldfish-os.de/config/), plus `android.json` for apps, kiosk, websites and reset
protection ([rules](android/config/API.md#androidjson), [example with Brave](web/public/android.json)). They stay in the browser tab and leave it only
through the cable. The installer has a [demo](https://guppy.wi7.net/install/?demo) that needs no tablet.

["Arrange the start screen"](https://guppy.wi7.net/start-screen/) on the same site sorts apps and bookmarks into dock, pages and folders, by dragging or by
keyboard, and makes the app sets for lessons. The result is an `android.json` for the cable, the QR code or the school
server. A start screen of 40 apps adds about 220 bytes to the QR code. If the code gets too fine with it (over 1500
bytes with a school server, 2900 without), the page leaves it out and says so.

## What closing the quick settings costs

On pupil tablets Android's quick settings and notifications are closed, otherwise a pupil could switch the Wi-Fi
off. Sound, brightness and rotation are in Guppy's own settings instead. Seen on emulators with Android 11 and 16:

- No notifications: LocalSend is only noticed while it is open. After a download Brave and
  Chrome show a message of their own with "Open".
- A finished timer rings. On Android 16 nothing appears on the screen; opening the clock
  shows it with a button to stop it.
- Android's signs for a running camera or microphone still appear (Android 11 has none). Android 16 hides its red sign for a screen
  recording; Guppy's own note "Remote view active" stays.
- When an admin has opened Android's settings on Android 16, the quick settings may stay closed until the
  screen has been off once.

## Bookmarks

A bookmark opens like an app, in a window of its own without an address bar. Pupils can use the website and get no
further into the web. The page "Websites as apps" of the web installer says what works there, and writes the rules
for websites that sign in elsewhere or need the browser.

## What "Block internet" covers

Every public address, for all apps. Private addresses stay open, so that the classroom and the school's
servers keep working. A web proxy with a private address would therefore lead around the block. If Android
gives such a proxy to the apps, the tablet does not report itself as blocked. A proxy entered in an app itself,
such as in Firefox, cannot be seen by Guppy: schools with a proxy should block the internet there.

## Notifications

The status bar of pupil tablets is closed, so Guppy shows notifications itself: only those of the apps with
`"notifications": true` in `android.json`, as a card at the top with a short sound. LocalSend receives only while it is
open, and says nothing about a waiting request ([why](docs/LOCALSEND.md)).

## Building

| Part | Commands |
| --- | --- |
| `android/` app and modules (JDK 21, Android SDK) | `./gradlew test :app:assembleDebug` |
| `web/` web installer (Node 22) | `npm ci`, `npm run dev`, `npm test`, `npm run build`, `npm run e2e` |
| `scripts/wallpapers.py` draws our own wallpapers (Python, NumPy, Pillow) | `scripts/wallpapers.py --only reef` |
| `scripts/app-drawings.py` takes drawings of app icons from Lawnicons | `scripts/app-drawings.py ../lawnicons` |
| `shared/config-fixtures/` files both parts are tested against | `python3 scripts/crosscheck-config.py --goldfish ../goldfish-os` |

Specification: [docs/SPEC.md](docs/SPEC.md) (German). Interface between installer and app:
[docs/SETUP-PROTOCOL.md](docs/SETUP-PROTOCOL.md). Releases: [docs/RELEASING.md](docs/RELEASING.md). Test of a
tablet model before buying: [docs/DEVICE-TEST.md](docs/DEVICE-TEST.md) (German).

## Licence

GPL-3.0-or-later, see [LICENSE](LICENSE). The web installer contains the font Google Sans Flex (OFL) and
Material Symbols (Apache 2.0). The app computes its colours with
[MaterialKolor](https://github.com/jordond/MaterialKolor) (MIT). Its wallpapers:
[CREDITS.md](android/app/src/main/assets/wallpapers/CREDITS.md). Drawings of app icons come from
[Lawnicons](https://github.com/LawnchairLauncher/lawnicons), and the way icons are made alike follows Android's Launcher3
(both [Apache 2.0](LICENSES/Apache-2.0.txt)).
