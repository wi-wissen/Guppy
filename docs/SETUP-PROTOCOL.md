# Setup protocol between web installer and app

`APP` = `io.github.wi_wissen.goldfish` (application ID and Kotlin namespace, never changes).
Everything runs in the ADB shell (uid 2000). Protocol version: 1.

## Checks and rights

The commands of the specification, in this order: `dumpsys account`, `pm list users`,
`dpm list-owners`; install the APK; `dpm set-device-owner APP/.admin.AdminReceiver`;
`cmd appops set APP PROJECT_MEDIA allow`; `cmd appops set APP MANAGE_EXTERNAL_STORAGE allow`;
`pm grant APP android.permission.WRITE_SECURE_SETTINGS`;
`cmd notification allow_listener APP/.notices.NoticeListener`.
The last one lets the app read the notifications of the apps a school allows (`notifications` in `android.json`). The setup
goes on if it fails; `settings get secure enabled_notification_listeners` shows whether it worked. The others must hold.
A retry must accept a step that is already done (APP is already device owner).
For some seconds after a start, Android 16 refuses `dpm set-device-owner` with "there are already some accounts"
although `dumpsys account` lists none (seen on an emulator, API 36). Repeat the command for up to 30 seconds.

## Configuration

`content write --uri content://APP.setup/<file>`, content on stdin, one call per file.

Files: `device.json` and `admin.json` (required), `network.json`, `classroom.json`,
`netdrives.json`, `desktop.json`, `server.json`, `android.json` and the wallpaper picture named in
`desktop.json`, always written as `wallpaper` (optional). Any other name is refused.
Limits: 256 KiB per JSON file, 20 MiB for the wallpaper. Files are staged and take effect with the finish.
Writing a file again replaces the staged one.

`content delete --uri content://APP.setup/files` removes everything that is staged. The installer calls it
before it writes, so that a second try with fewer files leaves nothing behind. An app that does not know the
call answers without an error; the installer then finds the old file in the status and stops.

`content write` cannot report a refused content, so the installer reads the status afterwards.

## QR setup

The page `qr/` of the website makes one QR code for all tablets of a room. Android's assistant reads it after six
taps on its first screen, loads the app and makes it the device owner. The code is a JSON object with the
[keys of Android](https://developer.android.com/reference/android/app/admin/DevicePolicyManager):

| Key (`android.app.extra.PROVISIONING_…`) | Value |
| --- | --- |
| `DEVICE_ADMIN_COMPONENT_NAME` | `APP/.admin.AdminReceiver`, with the full class name |
| `DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION` | `https://…/apk/guppy-<channel>.apk`, always the newest of the channel |
| `DEVICE_ADMIN_SIGNATURE_CHECKSUM` | SHA-256 of the signing certificate, base64url without `=` |
| `LEAVE_ALL_SYSTEM_APPS_ENABLED` | `true` |
| `WIFI_SSID`, `WIFI_PASSWORD`, `WIFI_SECURITY_TYPE`, `WIFI_HIDDEN` | from `network.json`; Android needs them readable |
| `ADMIN_EXTRAS_BUNDLE` | `{"guppy": "<sealed configuration>"}` |

Everything else is sealed, because a QR code is easily photographed. The page shows a setup code of ten characters
beside it, which is typed on each tablet together with the number:

`1.<salt>.<iv>.<data>`, each part base64url without `=`. Key: PBKDF2-HMAC-SHA256, 600,000 rounds, 16 bytes of salt,
32 bytes; password: the setup code in upper case without `-` and spaces (alphabet `0123456789ABCDEFGHJKMNPQRSTVWXYZ`;
`O` counts as `0`, `I` and `L` as `1`). Data: AES-256-GCM, 12 bytes of iv, 16 bytes of tag at the end, additional data
`guppy-qr-1`. Inside: raw DEFLATE of the UTF-8 JSON object
`{"room": "r204", "role": "pupil", "files": {"admin.json": "<text of the file>", …}}`. Never `device.json` and no
wallpaper. At most 256 KiB unpacked.

`QrSetup.open` in `:config` reads it; `shared/qr-fixtures/` holds test data for both parts. The app asks for code and
number in the activity for `ADMIN_POLICY_COMPLIANCE`, makes `device.json` itself and checks everything like a finish
over USB. Fields of the bundle that it does not know are ignored ([KNOX.md](KNOX.md)).

There is no shell in this setup, so the app takes the rights itself:

| Right | How |
| --- | --- |
| `PROJECT_MEDIA`, `MANAGE_EXTERNAL_STORAGE`, `WRITE_SETTINGS`, `SYSTEM_ALERT_WINDOW` | The device owner sets these app-ops for itself with `AppOpsManager.setMode(String, …)`, reads them back, and does so again at every start and in the device test. Nothing but these four, only for its own package |
| accessibility service | A person: the app opens Android's list, there "Guppy: remote control", the switch, "Allow". The app comes back by itself. Required, see [Switches](#switches) |
| access to notifications | A person: the app opens Android's page for it, there "Allow notification access" and "Allow". Required too |
| `WRITE_SECURE_SETTINGS` | Not available: `setPermissionGrantState` refuses it. Guppy therefore cannot turn its accessibility service on again after somebody has turned it off |

`setMode` is a system API: not in the SDK, but on Google's list of interfaces any app may call (`sdk,system-api` for
Android 11 to 16; no list for 17 was found), and `AppOpsService` lets the device owner in. A manufacturer or a later
version may refuse it. Then the app opens Android's page for the access to all files and does not finish without it,
because the reset could not delete downloads and photos. A missing `PROJECT_MEDIA` leaves one picture a second.

Without the accessibility service Guppy shows "Fernansicht aktiv" itself and sends no picture while Android hides that
note ([LOCK-TASK.md](LOCK-TASK.md)); `control` is missing in `features` of the classroom protocol. From Android 15 on the same service leads pupils away
from Android's settings, because there the device owner cannot suspend them; without it only the restrictions hold.
Google Play Protect blocks apps that are not on Google's
list ([PLAY-PROTECT.md](PLAY-PROTECT.md)).

A list of serial numbers, so that nobody has to type the number, is not part of the code: with 200 tablets the QR code
would need 3,400 to 3,800 bytes, and it holds 2,900 (measured; 30 tablets: 1,400 to 1,900).

## Switches

What only a person can switch on is required, on pupil and teacher tablets, over USB as with a QR code. After the finish the
home screen shows nothing but the page "Almost done" with the missing switch until it is on. Back, home and a restart lead to
the same page, no kiosk is in force, and Android's settings are open for it. After each switch the app comes back by itself, and
after the last one the start screen appears. "Device setup" with the admin password stays reachable from the page, for the
Wi-Fi and for removing the management: a tablet whose maker refuses a switch can be given back, not used.

| Name in `missing_switches` | Switch |
| --- | --- |
| `remote_control` | accessibility service "Guppy: remote control". Over USB the app switches it on itself |
| `notifications` | access to notifications. Over USB the installer switches it on before the finish: `cmd notification allow_listener APP/.notices.NoticeListener`. The app cannot do it itself |

This holds only for the setup. If a switch is lost later, the tablet goes on working and says so on the start screen; the
teacher sees "Remote control off", and "Device setup" leads to the switch. The start screen names missing notifications only where the school allows an app to notify. Tablets that were set up before this rule
are not asked. A further switch is one entry in `GuidedSwitch`; every tablet set up from then on asks for it.

## Status

`content read --uri content://APP.setup/status` prints one JSON object:

```json
{
  "protocol": 1,
  "version_name": "0.1.0",
  "version_code": 1,
  "device_owner": true,
  "project_media": true,
  "all_files": true,
  "secure_settings": true,
  "finished": false,
  "files": {
    "device.json": { "ok": true, "problems": [] },
    "network.json": { "ok": false, "problems": [{ "line": 3, "en": "…", "de": "…" }] }
  }
}
```

It never contains a value from a configuration file.

## Finish

`am broadcast -n APP/.setup.FinishReceiver` (ordered broadcast; the receiver requires
`android.permission.DUMP`, which the shell holds and ordinary apps cannot get).
Output: `Broadcast completed: result=<code>, data="<json>"`.

- `result=1`: accepted. data: `{"ok":true}`, and `{"ok":true,"missing_switches":["remote_control"]}` if a person still has to
  switch something on. The app waits up to eight seconds for that before it answers. The installer may say that the
  tablet is done only without `missing_switches`; otherwise the tablet shows the page above. The app then applies the configuration, resets the tablet and,
  about three seconds later, forbids USB debugging. Losing the USB connection after `result=1` is success.
- `result=2`: refused, nothing changed, the interface stays open. data:
  `{"ok":false,"problems":[{"code":"…","file":"…","line":0,"en":"…","de":"…"}]}`
  with `code` one of `not_device_owner`, `missing_right`, `missing_file`, `invalid_file`, `internal`.
- `result=0`: the receiver did not run, or the setup is already finished (then `status` fails too).

After a successful finish the provider and the receiver are disabled.

## The arrangement of a tablet

An admin can arrange the start screen on one tablet and take it over into the editor of the website. The tablet hands out

```json
{ "version": 1, "home": { "dock": [], "pages": [["com.android.deskclock"]], "all_apps": true },
  "names": { "com.android.deskclock": "Uhr" }, "not_installed": ["org.krita"] }
```

UTF-8, at most 256 KiB, `home` with the rules of `android.json`. Any other key is refused. "Classroom", "My files" and "Settings" are left
out: they stand there by themselves. If nobody has arranged anything by hand, it is `{ "version": 1 }`. `all_apps` is the value in force.
Gaps between tiles are not in the format, because tablets have different numbers of
columns. A page that does not fit goes on in an extra page right after it.

- `names`, optional: what the tablet calls the apps in `home`, not the bookmarks. A hint for people, shown as text; it never gets into `android.json`.
- `not_installed`, optional: what stood in the arrangement the admin began with and is not on this tablet. It is not in `home`. The website
  keeps those it has on the start screen, and says so.

The ways out of the tablet:

- **As a file:** `guppy-startseite.json`. It never counts as `android.json`, which would replace the apps of the school.
- **Over USB:** `content read --uri content://io.github.wi_wissen.goldfish.home/layout`. It answers the shell only, and only while an admin
  has allowed USB debugging in "Device setup".

The website shows it as a proposal, names the apps and bookmarks the school does not list, and changes nothing but `home`.

While USB debugging is not open, the address gives an error and no text. After reading, the website offers a restart
(`svc power reboot`), with which the app closes USB debugging again.

## Adding rights

A tablet that is set up can get missing rights over USB without a new setup. After a QR setup this is
`WRITE_SECURE_SETTINGS`, without which there is no dark design; a tablet that was set up before Guppy showed notifications lacks the
access to them as well. An admin turns on "Allow USB debugging" in "Device setup",
which holds until the next restart. The installer then

1. sees that Guppy is the device owner and that `content://io.github.wi_wissen.goldfish.setup/status` gives no answer: the
   setup is finished,
2. reads the four rights of "Checks and rights" from Android (`dumpsys package`, `cmd appops get`,
   `settings get secure enabled_notification_listeners`),
3. gives only the missing ones and reads them again, for up to five seconds: Android 16 notes the access to notifications a moment
   later,
4. waits twelve seconds, because Android stores a new right only some seconds later, and restarts the tablet with
   `svc power reboot`, also if nothing was missing. With the start the app locks USB debugging again.

Between the start and the moment the app applies its rules, adb is still open, but only to a computer that was allowed for
good: therefore the page asks not to tick "Always allow from this computer". In a kiosk Android may not show its question
(not measured), so the kiosk has to end first.

It installs nothing, sends no file and does not call the finish. A pupil tablet is emptied by the restart, as by every one.
