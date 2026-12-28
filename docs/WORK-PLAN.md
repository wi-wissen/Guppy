# Work plan

Three Claude Code sessions build Guppy in parallel, each on its own machine; a coordinating session
reviews and merges. Scope is `docs/SPEC.md`, all stages, without stopping before stage 1. Everything is
tested digitally; the real tablet comes at the end.

## The maintainer's rules

Check every question against these first. What they answer is decided and is not asked again.

1. **Like native Android.** No desktop mode, no taskbar. "All apps" lists all apps, on the start screen stands only what somebody
   put there. One exception, decided on 2026-12-28: the bar at the top, its notifications and quick settings are Guppy's own, so that it can
   show the user, being watched, "Melden" and the blocks, as Goldfish's taskbar does.
2. **Android's settings are only left out of our launcher.** The settings app is never hidden or disabled, no permanent lock task. Pupils make no
   real settings: Android's bar cannot be pulled down, and Guppy puts itself in front when a page of the settings opens.
3. **Otherwise like Goldfish OS:** users, sign-in, rooms and numbers, one configuration for the whole school, one interface for all in which
   teachers only have more rights, start screen fixed by the school. Goldfish OS itself changes only by a draft pull request with tests.
4. **On as many devices as possible,** Android 11 to 16, tablets and phones, also without Google.
5. **QR code or cable is enough.** The two switches and the cable are extras that can be added later. Viewing works without them.
6. **Always usable.** No block survives a restart, a missing server closes nothing. What a pupil can switch off (Wi-Fi, Bluetooth), Guppy
   switches on again.
7. **Basic apps from Fossify** wherever it works. Free apps through Guppy; for the Play Store we explain Google's way,
   which is used instead of Guppy.
8. **Nothing is in use yet:** no compatibility with old forms of Guppy, no drama about approvals and keys.
9. **Complete or not at all.** If a wish cannot be met completely, the maintainer decides: what is missing, on which version, which ways there are.
   Ask once, only if these rules do not answer it. A question of the maintainer is a question, not an order.

## Now: the last work before the proof of concept is closed

Decided by the maintainer on 2026-12-28. After this nothing new is started.

| What | Who |
|---|---|
| Guppy's own bar: whole on the start screen; in other apps a small button under Android's bar, with the accessibility service the marks in the bar and our view when it is pulled down | D, done (#181) |
| Standard list: ToonCraft, ProCraft, CapCraft and LibreTube come by themselves, Honeydew only on request (`extra`) | A and C, done (#192, #194) |
| XAPK and the F-Droid search on the school server, the new entries, inside goldfish-os#16 (stays a draft) | E, done |
| Home page with screenshots, set-up beginning with two ways, documentation with one page per topic, "Proof of Concept" | B, done (#172, #185, #188) |
| White blossoms as the wallpaper every tablet begins with, no date in the bar | coordinator, done (#191) |
| The projector page led away from after a crash of Guppy | D, done (#193) |
| LocalSend carries the tablet's name, and the person's after signing in, as on Goldfish OS | D, done (#197) |
| Everything together: one full run, website, then closed | coordinator |

Waits for the maintainer: goldfish-os#16, a day with a real tablet ([DEVICE-TEST.md](DEVICE-TEST.md)), the signing key and Google's registration,
and two issues at Fossify Keyboard (start in the tablet's language; managed configuration for the settings). Fossify closes pull requests
without an issue labelled "help wanted", so the issues come first. The patches lie on claude/trial-keyboard. Until the first one is taken the
keyboard stays out of the product.

Dropped: an operating system of our own, a small app without device management, the admin tablet over Wi-Fi.

Never tried: a real tablet and everything only it shows (projector, many tablets on one hub, Samsung's Auto Blocker, scanning with the camera,
battery); Android 12 to 15 with further users and with leading away from the settings; tapping "Abmelden" inside a further account.

Known limits, for the documentation and not to be repaired: [LOCK-TASK.md](LOCK-TASK.md) for what a reset cannot put back; "Further users" in
[SPEC.md](SPEC.md).

Repaired after the full run, each tried only by itself: the projector page that closed (#168, unit test only) and signing out of a further
account on Android 16 (#169, "accounts" twice on 16 and once on 11). The next night run is their first together with everything else.

Seen once or rarely in the emulator, cause not known:

- Android 11, "rules": a lock 0.44 s after an app was opened leads back to the start screen instead of that app.
- Android 16: the first request to the school server failed once, 1 of 10 (E).
- Android 11, not tried: somebody changes to a further account by another way than Guppy; its password page probably takes no keys then.
- CapCraft and Honeydew end themselves in the emulator, also without Guppy ([#190](https://github.com/wi-wissen/Guppy/issues/190) for CapCraft).
- In the tests rather than the app: "unplugged, the tablet is still locked" on Android 16 (the tablet was locked, Android still listed the
  monitor; the check should ask for the two one by one; the red on Android 11 before may be the same), "the quick settings open after the
  restart", contacts and "Manage" in "pupil" on 16.

Open, begun and set aside (E):

- *XAPK files that bring extra files (OBB).* Guppy refuses them before anything is installed. Android lets only an app that may install others write
  to `Android/obb`, and looks at that when a process starts. A trial with adb put a file there on Android 11 and 16, and the app found it, also after
  a reset and a restart: a process of its own, while the ban on unknown sources is lifted. As device owner Guppy can give itself the right without a
  person, and on Android 16 that whole way ran up to "installed". On Android 11 Guppy itself was gone from the screen in that moment, probably
  because Android ends an app whose right for this changes; not proven. Android 12 to 15 were not tried. Code: claude/app-extra-files. Before it
  comes back: no end of Guppy on Android 11, and a test for each condition: the ban holds again after an error, a killed process and a restart; no other
  installation gets in meanwhile; nothing is written outside of the app's folder, also not through a link the app has put there.
- *The school server's half* of "apps in several parts" and of the search for F-Droid's apps is in goldfish-os#16, which only the maintainer merges.
  The server refuses files with OBB as the tablets do. `android/e2e/school_apps.py` tests the way from the upload of an XAPK to the tablet.
- *Search for F-Droid's apps on the website* is on `main` (#161). A browser may not load F-Droid's index (no CORS header, 80 MB, 25.6 MB compressed), so the
  build of the website makes a list of 0.5 MB out of the signed index.

Open in the tests, resting: one restart less in the QR test (claude/e2e-proved-twice), shorter pauses in "rules" and "lessons", checks proved
twice in "Meine Dateien" and "Classroom", the image test of goldfish-os in three parts (claude/split-image-test there, never run), a build of the
goldfish-os image with the test scripts of goldfish-os#16. Not explained: one timeout in "two_networks" and "Process system isn't responding" in
"teacher", both on Android 16, seen once.

## Working together

- Each session owns the paths below. Need a change elsewhere? Ask the owner's session or the coordinator.
- Branch from `main`, small pull requests (draft until its tests pass), each leaving `main` buildable.
  Rebase on `main` often. The coordinator merges into `main`.
- Public Kotlin interfaces between modules are written first, in an `API.md` in the module.
- The code committed as "work in progress" was not finished and not tested. Check it before building on it.
- Automated tests are part of every piece. Screenshots of new screens (German, look at them, fix the
  visuals) are uploaded by CI as artifacts and committed small (WebP or PNG, under 300 KB each) in
  `docs/screenshots/<area>/` for the maintainer's status page.
- Never claim something works on a real tablet. List what only a real one can show in the pull request.
- Look into `goldfish-os` for names, colours, texts, formats and behaviour at any time.

## Tracks

### A: app (`android/app`, `android/e2e`, Gradle files)

1. Stage 0 and 1: device owner, protections, setup provider and finish per `SETUP-PROTOCOL.md`, reset at
   boot and on demand, lock task and kiosk (permanent and for some minutes), silent app installation and
   updates with signer check, "Geräte-Einrichtung" behind the admin password, device test page, start
   screen. Material 3, large-screen layout, light and dark, Goldfish colours, German and English.
2. `android/e2e/run.sh`: on an emulator (API 30 and 36, run by CI with KVM) as real device owner through the
   exact commands of the setup protocol: data gone after reset and reboot, protections, kiosk, lock page,
   capture and accessibility after a reboot, update without data loss.
3. Stages 2 to 4, Android side, on top of track C's modules: capture, encoding, input, overlay "Fernansicht
   aktiv", all switches of the comparison table, messages, show screen, teacher tablet UI.
4. Stage 6: teacher sign-in, settings from the server. Stage 7: QR setup, updates in the
   school network.

### B: installer, configuration, CI (`web`, `android/config`, `shared`, `.github`, `scripts`, README, docs)

1. `:config` with its fixtures, cross-checked against the original `goldfish_config.py`; both parts use the
   same fixtures.
2. CI first in a minimal form (it helps everyone): Gradle wrapper validation, Android lint and unit tests,
   web tests, then the emulator job for `android/e2e/run.sh` (API 30 and 36). `release.yml` with a protected
   environment for `stable`, `scripts/create-signing-key.sh`, `docs/RELEASING.md`, `docs/DEVICE-TEST.md`.
3. Web installer: Vue 3 Options API (no `setup`), Tailwind 4, TypeScript, Tango. German and English with the
   structure of the Goldfish OS site (English at the root, German under `de/`), Material 3 look, landing
   page plus installer, demo with a simulated tablet, retry at the failed step, `inventory.csv`.
   End-to-end tests with Playwright.
4. Stage 5 in a new pure JVM module `android/drives`: SMB (smbj) and WebDAV (OkHttp), tested against local
   Samba and WebDAV servers, the app side of stage 5 is with track A.
5. Stage 7: device list, QR code page.
6. Stage 6, server side of the tablet, in a new pure JVM module `android/server` (taken over from track C on
   2026-12-27): pairing, teacher sign-in, certificate until midnight, settings from the server, tested against
   the server code of `goldfish-os`.
7. (Moved to track A on 27 Dec 2026: the DocumentsProvider and the "Meine Dateien" screens.)
8. Proofs in CI: the real web installer against the real APK, and the minified build started on the emulator.
   (The QR setup in the app and the app side of stage 6 are with track A.)

### C: classroom (`android/classroom`, pull request in `goldfish-os`)

1. Pure JVM module: messages, limits, SSH server and client (Apache MINA SSHD, Ed25519, OpenSSH
   certificates, principal, host certificate signed by the school key), RFB 3.8 both ways, mDNS, webfilter
   rules. The code in `goldfish-os/classroom/` is authoritative.
2. Interoperability tests against that Python code and OpenSSH, in both directions, in CI.
3. `goldfish-os`: the fields `platform` and `features` and the commands `reset` and `kiosk`, backward
   compatible, with tests, as a draft pull request. Never merged by a session: the maintainer decides.
4. Teacher logic: rooms, tiles, connections, showing the own screen encoded once for many receivers,
   permissions until midnight. Then a load test with up to 800 simulated devices.
