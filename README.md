# Guppy

Goldfish for Android tablets. Guppy turns tablets into shared devices of a school: after every restart they
are tidy again. It reads the same configuration files as [Goldfish OS](https://goldfish-os.de/), and both are
being built to work together in one classroom.

> **Proof of Concept.** Guppy works in emulators with Android 11 and 16. It has never been tried on a real tablet, has no
> signing key of its own yet, and is not for productive use. There is no release: the website offers a preview app, for tests only.
> Once the permanent key exists, tablets with a preview have to be reset ([docs/RELEASING.md](docs/RELEASING.md#the-preview-app)). [docs/STATUS.md](docs/STATUS.md) says where the project stands.

- **Forgets everything.** One shared guest account; downloads, photos, browser history and app data are gone
  after a restart.
- **Works alone.** Rules, apps and Wi-Fi are on the tablet. A school server is never required.
- **Set up in the browser.** Enter room and number, then plug in the USB cable or scan a QR code with the tablet.

## Requirements

Tablets with Android 11 or later. For the cable: a computer with Chrome or Edge (or an Android device with Chrome) and a
USB cable that carries data. For the QR code: a Wi-Fi, and the code on a screen or on paper.

## Setting up a tablet with the cable

1. Reset the tablet and finish the assistant without a Google account.
2. Turn on USB debugging and connect the tablet.
3. Open the [web installer](https://guppy.wi7.net/install/?cable), enter an admin password, room and number, and the Wi-Fi if you like, click "Set up".

[With a QR code](https://guppy.wi7.net/docs/cable/) a tablet needs no cable and no computer beside it. The page shows what each way can do.

Everything else has a standard and can be changed on the same page: apps, bookmarks and appearance, start screen, network
drives, the classroom's key and the school server. What you enter stays in the browser tab and leaves it only through the cable.
The classroom is on from the start:
the page makes the school's key, and before the first tablet it asks to save the settings as one file, because every tablet needs the same key.
The next time that file is loaded at the top. The files in it are those of Goldfish OS (`admin.json`, `network.json`, `classroom.json`,
`netdrives.json`, `desktop.json`, `server.json`), plus `android.json` for the tablets ([rules](android/config/API.md#androidjson)); files of
a Goldfish stick can be loaded as well. The installer has a [demo](https://guppy.wi7.net/install/?demo) that needs no tablet.

The [documentation](https://guppy.wi7.net/docs/) explains every step and setting with pictures, in German and English. Most topics can be edited
on their page, each file on its own. Its texts lie in `web/src/docs`.

["Arrange the start screen"](https://guppy.wi7.net/start-screen/) on the same site sorts apps and bookmarks into dock, pages and folders, by dragging or by
keyboard, and makes the app sets for lessons. The result is an `android.json` for the cable, the QR code or the school
server. A start screen of 40 apps adds about 220 bytes to the QR code. If the code gets too fine with it (over 1500
bytes with a school server, 2900 without), the page leaves it out and says so.

## The bar at the top, and Android's settings

The notifications and quick settings that come from the upper edge are Guppy's own, the same for pupils and teachers. The bar
says whose tablet it is, what the teacher has blocked, and whether somebody watches. In other apps Android's bar with its clock
stays, but it cannot be pulled down; without the accessibility service a small tab below it opens Guppy's view. An app in full
screen has neither. Android's settings stay out of a pupil's reach: up to Android 14 the settings app is suspended, on Android 15
and newer Guppy leads back to the start screen, so a page can flash up for a moment. What a reset puts back and what it
cannot, and what a QR code alone does not allow, stands in [docs/LOCK-TASK.md](docs/LOCK-TASK.md).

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

Android's bar is closed, so Guppy shows them, only those of the apps with `"notifications": true` in `android.json`: as a card at
the top with a short sound, and in the list. That needs the access to notifications; without it nobody sees any, and the list
says so. The rule is the same on teachers' tablets. LocalSend receives only while it is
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
The picture of Honeydew (`docs/screenshots/app/app-honeydew.webp`) is cut from one of the
[Honeydew](https://github.com/daijro/honeydew) project, © The Honeydew contributors, GPL-3.0-or-later.
