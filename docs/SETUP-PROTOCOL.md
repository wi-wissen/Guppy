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
`admin.json` holds two passwords: `password`, the admin password for teaching, and `root_password`, the main password for everything.
Each has at least 12 characters, and they are different. A file on its own may hold one of them only; the installer asks for the other one, and
the tablet refuses a finish without both. It stores a hash of each, never a password. `classroom.json` holds `private_key` alone. The form
with `school_public_key` comes from the school server only and is refused here. A pupil tablet signs its own certificate with the key and then
deletes it, see [The classroom's certificate](#the-classrooms-certificate).

Limits: 256 KiB per JSON file, 20 MiB for the wallpaper. Files are staged and take effect with the finish.
Writing a file again replaces the staged one.

`content delete --uri content://APP.setup/files` removes everything that is staged. The installer calls it
before it writes, so that a second try with fewer files leaves nothing behind. An app that does not know the
call answers without an error; the installer then finds the old file in the status and stops.

`content write` cannot report a refused content, so the installer reads the status afterwards.

## QR setup

With "With QR code" the page of the installer makes a QR code, for one tablet or for the whole school. Android's assistant reads it
after six taps on its first screen, loads the app and makes it the device owner. The code is a JSON object with the
[keys of Android](https://developer.android.com/reference/android/app/admin/DevicePolicyManager):

| Key (`android.app.extra.PROVISIONING_…`) | Value |
| --- | --- |
| `DEVICE_ADMIN_COMPONENT_NAME` | `APP/.admin.AdminReceiver`, with the full class name |
| `DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION` | `https://…/apk/guppy-<channel>.apk`, always the newest of the channel |
| `DEVICE_ADMIN_SIGNATURE_CHECKSUM` | SHA-256 of the signing certificate, base64url without `=` |
| `LEAVE_ALL_SYSTEM_APPS_ENABLED` | `true` |
| `WIFI_SSID`, `WIFI_PASSWORD`, `WIFI_SECURITY_TYPE`, `WIFI_HIDDEN` | from `network.json`; Android needs them readable |
| `ADMIN_EXTRAS_BUNDLE` | `{"guppy": "<settings>"}`. Left out for the [station](#station-many-tablets) |

The settings are the raw DEFLATE of a UTF-8 JSON object, at most 256 KiB unpacked:

```json
{"room": "r204", "number": "07", "role": "pupil", "admin": "pbkdf2-sha256$600000$<salt>$<hash>", "main": "pbkdf2-sha256$600000$<salt>$<hash>", "files": {"network.json": "<text of the file>"}}
```

- `room` and `number`: what is missing the tablet asks for. Never a number without a room; a key without a value is left out. If they
  are there, they have to fit the rule for names, otherwise the app calls the code unreadable.

  | In the code | The tablet |
  | --- | --- |
  | neither: one code for the whole school | asks for "Room" and "Number" |
  | the room | asks for both, the room is filled in and can be changed |
  | both: one code per tablet | asks nothing and shows its name large |

- `admin` and `main`, both required: the hashes of the admin password and the main password in the form in which the app stores them:
  PBKDF2-HMAC-SHA256 of the password in NFC, 16 bytes of salt, 32 bytes, both in base64 without `=`. The passwords themselves are in no code.
  The app keeps the hashes as they are. Over USB nothing changes: there `admin.json` holds the passwords, and a hash is refused.
  The second hash costs 80 bytes. A code with Wi-Fi, school key and pairing key has 1,520 bytes open and 1,580 sealed, 131 or 135 dots a side
  instead of 127 or 131.
- `updates`, optional: `"testing"` if somebody has chosen the test version although there is a stable one. The tablet then stays on that
  channel, as with `updates` in `device.json`. Anything else, or nothing: `stable`. An app from before this key ignores it.
- `files`: never `device.json`, `admin.json` or a wallpaper.

`guppy` is the text of these settings, open or sealed, each part base64url without `=`:

- `0.<data>`: open. **Whoever has a photo of it has the Wi-Fi, the school's key and the pairing key**, and can try passwords without
  a limit. That is one reason for at least 12 characters. The page never prints such a code, and hides it after three minutes or
  when the page loses the focus. It is the default for one tablet.
- `1.<salt>.<iv>.<data>`: sealed with a setup code of ten characters. Key: PBKDF2-HMAC-SHA256, 600,000 rounds, 16 bytes of salt, 32
  bytes; password: the setup code in upper case without `-` and spaces (alphabet `0123456789ABCDEFGHJKMNPQRSTVWXYZ`; `O` counts as
  `0`, `I` and `L` as `1`). Data: AES-256-GCM, 12 bytes of iv, 16 bytes of tag at the end, additional data `guppy-qr-1`. It is
  the default for the whole school, because that code is printed and kept. The page never shows the setup code together with the QR code.

`QrSetup` in `:config` reads both; `shared/qr-fixtures/` holds test data for both parts. In the activity for
`ADMIN_POLICY_COMPLIANCE` the app asks for the setup code if the settings are sealed, then for room and number if they are
missing, shows the name, makes `device.json` itself and checks everything like a finish over USB. Nothing notices a number that two
tablets get by hand. Fields it does not know are ignored ([KNOX.md](KNOX.md)).

There is no shell in this setup, so the app takes the rights itself:

| Right | How |
| --- | --- |
| `PROJECT_MEDIA`, `MANAGE_EXTERNAL_STORAGE`, `WRITE_SETTINGS`, `SYSTEM_ALERT_WINDOW`, on Android 15 and newer `GET_USAGE_STATS` | The device owner sets these app-ops for itself with `AppOpsManager.setMode(String, …)`, reads them back, and does so again at every start and in the device test. Nothing but these five, only for its own package |
| accessibility service | A person: the app opens Android's list, there "Guppy: remote control", the switch, "Allow". The app comes back by itself. An extra, see [Switches](#switches) |
| access to notifications | A person: the app opens Android's page for it, there "Allow notification access" and "Allow". An extra too |
| `WRITE_SECURE_SETTINGS` | Not available: `setPermissionGrantState` refuses it. Guppy therefore cannot turn its accessibility service on again after somebody has turned it off |

`setMode` is a system API: not in the SDK, but on Google's list of interfaces any app may call (`sdk,system-api` for
Android 11 to 16; no list for 17 was found), and `AppOpsService` lets the device owner in. A manufacturer or a later
version may refuse it. Then the app opens Android's page for the access to all files and does not finish without it,
because the reset could not delete downloads and photos. A missing `PROJECT_MEDIA` leaves one picture a second.

Without the accessibility service Guppy shows "Fernansicht aktiv" itself and sends no picture while Android hides that
note ([LOCK-TASK.md](LOCK-TASK.md)); `control` is missing in `features` of the classroom protocol. From Android 15 on, where the device owner cannot
suspend Android's settings, Guppy leads pupils away from them with the service and without it.
Google Play Protect blocks apps that are not on Google's
list ([PLAY-PROTECT.md](PLAY-PROTECT.md)).

A list of serial numbers, so that nobody has to type the number, is not part of the code: with 200 tablets the QR code
would need 3,400 to 3,800 bytes, and it holds 2,900 (measured; 30 tablets: 1,400 to 1,900).

## Station: many tablets

For whole classes. A fresh tablet scans one QR code, is plugged into the computer and gets everything else over USB. Nothing is
typed on it. The QR code is the same for every tablet and room.

**QR code.** The keys of "QR setup" without `ADMIN_EXTRAS_BUNDLE`: address and signature of the app, and the Wi-Fi. No sealed
configuration, no setup code. Name and password of the Wi-Fi are readable in it.

**App.** When Android's assistant ends without a sealed configuration, or after "Use USB instead", Guppy makes itself the home screen at once
(undone if the management is removed) and shows only the page "Connect this tablet to the computer". It

1. switches USB debugging on (`setGlobalSetting(ADB_ENABLED)`) when the page appears, and again whenever power or USB is connected,
2. asks for one tap on Android's question "Allow USB debugging?", which nobody can answer for the person, with "Always allow
   from this computer" unticked,
3. switches debugging off 30 minutes after it was opened or after the last call to the setup interface, whichever is later, and
   deletes what was staged. The end is stored, so an update of the app does not lose it. A button opens it again if plugging in does not.

As soon as a valid `device.json` is staged, the page shows the tablet's name large. `DISALLOW_DEBUGGING_FEATURES` stays off until
the finish and is set with it, as after every setup.

**Installer.** The steps of the USB setup, with these differences if Guppy is the device owner already and `status` answers with
`"finished": false`:

- It installs the app only if `version_code` in the status is lower than its own, and never calls `dpm set-device-owner`. An app with
  another signature (a build of somebody's own, or a preview from before 2027) cannot be replaced: reset the tablet and scan the current QR code.
- Accounts and users are not looked at again: Guppy manages the tablet already. Rights, configuration, status and finish are the same. All rights come over USB, so no
  switch is left for a person.
- If `status` does not answer, the tablet is set up already: the page says so and leaves it alone.

**Name.** Two fields as in Goldfish OS, "Room" (for example `r204`) and "Number" (for example `07`), both typed by a person; the
tablet is called `<room>-<number>`. The number field always shows the number the next tablet gets.

- Every tablet has its own connection and its own steps; a failure of one stops no other. It is known by its serial number.
- The shown number belongs to the tablet whose connection is allowed first. The field counts on at that moment (`07`, `08`; `a9`,
  `a10`) and can be changed before the next one.
- A failed tablet keeps its room and number for the retry, also if it comes back later. If the person gives it up, its number is
  free: the page says so and offers it for the next tablet, so that no gap stays unnoticed.
- A name that this page or a loaded `inventory.csv` already has for another tablet is not given out. The page skips it when it counts
  and refuses it when it is typed.
- Changing the room empties the number. No tablet starts until a person has typed the first one. Tablets already running keep theirs.
- A number without digits at the end cannot count: the next one has to be typed.

**Afterwards.** After the finish and the reset the tablet shows its name large and "Done, you can unplug" until somebody taps "Done".
That is remembered: a restart does not bring it back.

Plugged-in tablets appear by themselves only where the browser's policy `WebUsbAllowDevicesForUrls` names this website and
the maker's `vendor_id`. Without it, each tablet is chosen once in the browser's window.

Open, needs a real tablet: how many tablets a hub and a browser carry at once; whether every maker lets the device owner switch USB
debugging on; whether Android shows its question above Guppy as the home screen; and Samsung's Auto Blocker, on by default since
One UI 6.1.1, which blocks "commands over USB".

## Switches

Two things only a person can switch on, if they did not come over USB. They are **extras, no condition**: every setup is complete without them, and they can follow at
any time, by hand in "Device setup" or over USB ([Adding rights](#adding-rights)).

| Name in `missing_switches` | Switch | Without it |
| --- | --- | --- |
| `remote_control` | accessibility service "Guppy: remote control". Over USB the app switches it on itself | no control for the teacher |
| `notifications` | access to notifications. Over USB the installer switches it on before the finish: `cmd notification allow_listener APP/.notices.NoticeListener`. The app cannot do it itself | nobody sees notifications of the apps a school allows |

After a setup with a QR code or as a station the tablet shows its name large and, below it, which of the two can still follow, until somebody taps "Done". The start screen
does not remind of a switch that was never on. If one was on and gets lost, the start screen says so. A further switch is one entry in `GuidedSwitch`.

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

- `result=1`: accepted. data: `{"ok":true}`, and `{"ok":true,"missing_switches":["remote_control"]}` if a person can still
  switch something on. The app waits up to eight seconds for that before it answers. The tablet is done in both cases; the installer names what can follow. The app then applies the configuration, resets the tablet and,
  about three seconds later, forbids USB debugging. Losing the USB connection after `result=1` is success.
- `result=2`: refused, nothing changed, the interface stays open. data:
  `{"ok":false,"problems":[{"code":"…","file":"…","line":0,"en":"…","de":"…"}]}`
  with `code` one of `not_device_owner`, `missing_right`, `missing_file`, `invalid_file`, `internal`.
- `result=0`: the receiver did not run, or the setup is already finished (then `status` fails too).

After a successful finish the provider and the receiver are disabled.

## The classroom's certificate

A pupil tablet proves its name to a teacher with an SSH host certificate for its own key and exactly that name, signed with the school's key and
without an end. In daily use it holds the public half of the school's key only. Where the certificate comes from:

| | With a school server | Without one |
| --- | --- | --- |
| At the setup | the tablet reports its name (`/v1/report`), then `POST /v1/classroom/host-certificate` with its public key | it signs once with the `private_key` of `classroom.json`, then deletes that key |
| A new name | by itself, right after the report | `classroom.json` once more: "Device setup", page "Device", "Choose file" |
| A new school key | by itself, with the next settings | a new setup |

Until it has a certificate that fits, the tablet is not in the classroom, and "Device setup" says why. If another device had the name in the last
14 days, the server refuses (409) until somebody removes the old device in the app "Schulserver".

A fixed teacher tablet needs the private key. It has it from `classroom.json`, or from the `locked_key` of the school server: the same key,
encrypted by OpenSSH with the admin password of the school. "Classroom" asks for that password once and keeps the key encrypted.

## The arrangement of a tablet

An admin can arrange the start screen on one tablet and take it over into the editor of the website. The tablet hands out

```json
{ "version": 1, "home": { "dock": [], "pages": [["com.android.deskclock"]] },
  "names": { "com.android.deskclock": "Uhr" }, "not_installed": ["org.krita"] }
```

UTF-8, at most 256 KiB, `home` with the rules of `android.json`. Any other key is refused. "Classroom", "My files" and "Settings" are left
out: they stand there by themselves. If nobody has arranged anything by hand, it is `{ "version": 1 }`.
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
