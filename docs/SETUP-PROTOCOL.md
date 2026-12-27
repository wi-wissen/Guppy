# Setup protocol between web installer and app

`APP` = `io.github.wi_wissen.goldfish` (application ID and Kotlin namespace, never changes).
Everything runs in the ADB shell (uid 2000). Protocol version: 1.

## Checks and rights

The commands of the specification, in this order: `dumpsys account`, `pm list users`,
`dpm list-owners`; install the APK; `dpm set-device-owner APP/.admin.AdminReceiver`;
`cmd appops set APP PROJECT_MEDIA allow`; `cmd appops set APP MANAGE_EXTERNAL_STORAGE allow`;
`pm grant APP android.permission.WRITE_SECURE_SETTINGS`.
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
| `PROJECT_MEDIA`, `MANAGE_EXTERNAL_STORAGE`, `WRITE_SETTINGS` | The device owner sets these app-ops for itself with `AppOpsManager.setMode(String, …)`, reads them back, and does so again at every start and in the device test. Nothing but these three, only for its own package |
| accessibility service | A person: the app opens Android's list, there "Guppy: remote control", the switch, "Allow". The app comes back by itself. The step can be skipped |
| `WRITE_SECURE_SETTINGS` | Not available: `setPermissionGrantState` refuses it. Guppy therefore cannot turn its accessibility service on again after somebody has turned it off |

`setMode` is a system API: not in the SDK, but on Google's list of interfaces any app may call (`sdk,system-api` for
Android 11 to 16; no list for 17 was found), and `AppOpsService` lets the device owner in. A manufacturer or a later
version may refuse it. Then the app opens Android's page for the access to all files and does not finish without it,
because the reset could not delete downloads and photos. A missing `PROJECT_MEDIA` leaves one picture a second.

Without the accessibility service the tablet cannot show "Fernansicht aktiv", so it sends no picture at all, and
`control` is missing in `features` of the classroom protocol. From Android 15 on the same service leads pupils away
from Android's settings, because there the device owner cannot suspend them; without it only the restrictions hold.
Google Play Protect blocks apps that are not on Google's
list ([PLAY-PROTECT.md](PLAY-PROTECT.md)).

### Known tablets

So that nobody has to type the number, the sealed object may hold a list of tablets whose serial numbers the website
knows from `inventory.csv`:

`"tablets": [["r204", "01", "<hashes>"], ["r204", "17", "<hashes>"], ["r205", "01", "<hashes>"]]`

Each entry is a run of tablets with consecutive numbers: room, number of the first tablet, and the first 4 bytes of
SHA-256 over each serial number (without spaces around it, upper case, UTF-8), one after the other, base64url without
`=`.

- **Numbers** are text. The next one is one more, with at least the same width: `09`, `10`; `99`, `100`. A number that is
  not only digits is a run of its own with one hash. Every number, also the last of a run, follows the rules of
  `device.json`.
- **Size:** at most 1,000 tablets in all runs together; a run may be as long.
- **Precedence:** a room in the list counts instead of the room of the sealed object. The role is always that of the
  sealed object, so teacher tablets need a code of their own.
- **Which serial number:** the app reads `Build.getSerial()`. The website takes what `inventory.csv` holds, which the
  installer reads over ADB (`ro.serialno`). Both are the same on emulators with Android 11, 14 and 16. On some makers'
  tablets they may differ from each other or from the label on the box: unverified.
- **Permission:** Android tells the serial number even to the device owner only with `READ_PHONE_STATE`. The app grants it
  to itself with `setPermissionGrantState`, only if the code has a list and nobody has typed a number. From Android 13 on
  it gives it back with `revokeSelfPermissionOnKill`; to take it back at once would kill the app during the setup.

The website refuses two tablets with the same serial number, the same four bytes or the same name. The app looks for
its own serial number when the field for the number is left empty. If it is not in the list, fits more than one entry or
cannot be read, that is no error: somebody types the number. The name found is shown before it is taken, like one that
was typed. A typed number always counts, with the room of the sealed object. A code without the list, and an app that does
not know the list, work as before. A list that is not written like this makes the whole code unreadable.

Measured with 4 bytes for each tablet: 30 tablets add about 200 bytes to the QR code, 100 about 600, 200 about 1,150.
Nobody has measured yet what the camera of a tablet can read from a screen.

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

- `result=1`: accepted. data: `{"ok":true}`. The app then applies the configuration, resets the tablet and,
  about three seconds later, forbids USB debugging. Losing the USB connection after `result=1` is success.
- `result=2`: refused, nothing changed, the interface stays open. data:
  `{"ok":false,"problems":[{"code":"…","file":"…","line":0,"en":"…","de":"…"}]}`
  with `code` one of `not_device_owner`, `missing_right`, `missing_file`, `invalid_file`, `internal`.
- `result=0`: the receiver did not run, or the setup is already finished (then `status` fails too).

After a successful finish the provider and the receiver are disabled.
