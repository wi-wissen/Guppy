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
