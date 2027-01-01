# Status

Nothing has been tested on a real tablet yet.

## Decisions of the maintainer

- 2026-12-27: Vue components use the Options API.
- 2026-12-27: No stop before stage 1. This replaces the stage gate in the specification ("Erst danach
  beginnt die nächste"): all stages are built and tested digitally, the real tablet comes at the end.
- 2026-12-27: The coordinating session merges reviewed pull requests into `main` of this repository on its own. The pull request in `goldfish-os` stays a draft; only the maintainer merges it.
- 2026-12-27: Android 11 stays the oldest supported version. Android 12 would remove only four of ten version checks.
- 2026-12-27: The Pixel Launcher is the model of the start screen, not a copy one to one: it feels the same and has less in it. What a
  school does not need is left out. Apps and bookmarks look the same.
- 2026-12-27: The reset empties apps completely, Android cannot separate settings from cache. Planned: large content of the school stays in a
  checked shared folder; a whole app stays only if the school says so, and an admin can empty it at any time.
- 2026-12-27: One configuration for the whole school, as in Goldfish OS. No layouts or app lists per room.
- 2026-12-27: Every platform feels native. Goldfish OS follows GNOME, Guppy follows Android and Material 3: gestures,
  spacing, motion and wording of Android go before our own forms. Shared are name, colours, wallpapers and functions.
- 2026-12-27: No session of an earlier day goes on. Pupil tablets sign out and reset after a night, at the latest before the screen shows
  anything. No setting. The laptops get the same rule as a draft in `goldfish-os`. Teacher tablets are never emptied. Built: a
  used tablet is emptied at midnight with the screen off. If Android has not woken it by then, the app of the day before can be seen for a moment after switching on.
- 2026-12-27: Teachers restrict a class to chosen apps: the start screen, a set prepared by the school, or their own choice. Planned.
- 2026-12-27: Pupils get notifications only from apps the school allows. Planned.
- 2026-12-27: Pupils never make real settings. Android's settings and quick settings stay closed on pupil tablets, without a choice.
- 2026-12-27: The set-up ends only when every switch is set. Before that nobody reaches the start screen, also after a restart. Planned
  for both switches: remote view and access to notifications. One way only for notifications, a listener service.
- 2026-12-27: Phones become a target, mainly without a SIM card: instead of pocket calculators, with only GeoGebra open in maths. Nothing
  of it is tested yet.
- 2026-12-27: The same basic apps on every device whatever the maker, set as default. Candidates are the Fossify apps. Planned.
- 2026-12-27: Blocks end with a restart on purpose, as in Goldfish OS: a device must always be usable and never depend on a server or a
  teacher's device that is missing. The teacher's device puts the switches of the room back as soon as it sees the device again.
- 2026-12-27: Set-up by QR code without a computer (#50) is on `main`; one switch is left for a person. Google's approval is still missing, Play Protect
  can warn until then.
- 2026-12-27: The new look (#47) is on `main`: icons in one shape for apps and bookmarks, tinted if the school wants it, the chosen colour, a start
  page with a sheet for all apps. Five-fold run 45 of 45 jobs, full run after merging `main` 21 of 21.
- 2026-12-27: The switches of the set-up are required (#67): without them the tablet shows "Almost done" instead of the start screen, after the
  QR code and over USB. A switch lost later does not lock anybody out.
- 2026-12-27: Android's own file app is to show the drives, Guppy's page is the way out where it is missing. Not Material Files: its FTP server
  gave files away without a password, and an account of one's own got past the block.
- 2026-12-27: The battery and deep sleep were never tested; the emulators are always awake. Being looked into now, together with faster tests.
- 2026-12-27: Tablets fetch their apps from the school server or its caches (#46). The server side is a
  draft in goldfish-os (8). A Windows server and Nextcloud are untested.
- 2026-12-27: A website can be the only allowed app; it opens in Guppy's own window and never lets the browser in (#48, #91, #93).
- 2026-12-27: One run without an unexplained red is enough before a merge. Repeats run only at night, on main (the maintainer: too much was open, too little came together).
- 2026-12-27: Android 17 cannot be tested yet: with software graphics Google's emulator lacks a function every image of it needs.
  Setup, reset and update passed there, the lock is open: [ANDROID-17.md](ANDROID-17.md). Again with a new emulator from Google.
- 2026-12-27: Files that wait are sent again by themselves (#73), a tablet starts every day empty (#74), a restriction to certain apps also begins
  while another app is in front after a restart (#82). Merged with one red check on Android 11, "internet back again": after the block ended the
  way out took more than 20 s once. The cause is most likely the test: it sets
  a wrong web proxy just before, after which Android may take up to 64 s to try the way out again. #53 corrects the check, #58 will measure the way out
  after an ordinary block.
- 2026-12-27: The second app for the emulators is made out of the first in 2 s instead of being built again in 102 s; at night both are built (#89).
- 2026-12-27: "Always" in Android's dialog for choosing an app outlives the reset on Android 11 and 16; two ways around it are being tried.
- 2026-12-27, wishes of the maintainer: the reset after signing out is no longer a choice on pupils' tablets (A); Miracast to the projector, on
  teachers' tablets first (G, finding); an admin arranges the start page on a tablet and the school's configuration takes it over (D and B); active
  blocks in the status bar, swiping down on the left opens notifications, on the right quick settings (D, pictures first). No local users beside
  Guppy's: every right, block and the classroom would have to be set up again for each of them.
- 2026-12-27, battery (track I, measured in the emulator only): locks and blocks survive deep idle. Decided: on battery a pupils' tablet disconnects
  when its screen goes off and the teacher sees "asleep"; on the charger it stays connected; the recording ends with the screen in both cases. Found
  on the way: a lock lifted while a tablet was away stays on it (to be cured first), and new settings are looked for only when the app starts.
- 2026-12-27, corrections of the maintainer: teachers' tablets of a school are shared devices too, so signing out, a restart and a new day empty them
  like a pupils' tablet (A). Guppy's own shade comes down over every app: allowed notifications on the left, our quick settings on the right, active
  blocks beside the clock; Android's own stays closed (D, with F's filter).
- 2026-12-27: Miracast depends on the maker, an app cannot add it: [MIRACAST.md](MIRACAST.md) (#101). The button for teachers is draft #104, never tried
  with a projector. What sleep does to a tablet: [SLEEP.md](SLEEP.md) (#99); #100 and #102 are the drafts for it.
- 2026-12-27: The first search for apps after a setup was never repeated when there was no connection; #97 cures it.
- 2026-12-27: Brave set up by the school (#51) and its bookmarks (#72) are on `main`. Merged with one red check on Android 11, the first search for apps
  without a connection (#97); the last merge changed only one line of wiring, so the run on `main` is its test. The Brave tests run at night and by hand.
- 2026-12-27: Connections to the school stay in its network beside mobile data (#53), single pictures give up after 3 s. Merged with one red check on
  Android 16 in its new test: after the sign-in the person's wallpaper is not set for 20 s. Red in both attempts, so not chance;
  the cause is not known yet and is being looked for (track D). Expect it red on `main` until then.
- 2026-12-27: The run of `main` after #82 had one red check, "internet back again" on Android 11 once more; #53 corrects that check.
- 2026-12-27: Notifications only of the apps the school allows, with the switch at the setup and in the web installer (#81 with #78, #79, #80).
  Every job green on Android 11 and 16; together with #53 only the run of `main` judges it.
- 2026-12-27, decision of the maintainer: one user interface for everybody, as in Goldfish OS. Whoever is recognised as a teacher, by signing in or because
  the device is set up that way, only has more rights. So Android's shade and settings will be closed on teachers' tablets too. Not built yet (track A, D).
- 2026-12-27: A search for apps that found no network is repeated after 15 s, 1, 5 and 15 min (#97). Emulator and school server three times on Android 11
  and 16; one job repeated, because the school server of the test had not started (#115).
- 2026-12-27: Bookmarks open in windows of their own, without the browser's bars (#48). 38 of 39 emulator jobs green on Android 11 and 16. The red one is
  not its own: an app that has only just opened when the teacher locks does not come back after the lock. Measured with 20 rounds each on Android 16: 10 of 20
  on main and 10 of 20 with #48; two seconds after the opening 1 and 0 of 10. Decision of the maintainer
  (2026-12-28): it stays so. The emulator test only notes it.
- 2026-12-27: The red wallpaper check on Android 16 (see #53) is cured (#121): after a setup with the start screen open all the time nothing started what
  follows a person's look. `two_networks` three of three green on Android 16.
- 2026-12-27: A file that waits is sent as soon as the tablet wakes (#106). 23 of 25 emulator jobs green on Android 11 and 16; one red for want of #97, which was
  not in it yet, one never started, because the Android image arrived damaged. Both are being repeated.
- 2026-12-27: The school server of the tests always starts, or says why not (#115). `school_apps` six of six green on Android 11 and 16.
- 2026-12-27: The website is published at https://guppy.wi7.net/, the address the maintainer chose. The app and the school server's cache learn it with #126 and
  goldfish-os #8; the order is in docs/RELEASING.md.
- 2026-12-27: A monitor that has been unplugged is no longer taken for the display in use (#114). Every job green on Android 11 and 16 but the wallpaper check,
  cured since by #121.
- 2026-12-27, word of the maintainer: nothing of Guppy is in use yet, so no backward compatibility with an old address or an old format of our own before the
  first release. Compatibility with `goldfish-os` stays, it is in use.
- 2026-12-27: The reset also empties pupils' keyboards and the storage that apps share, and pupils' devices make no calls (#83 with #77). Emulator and school
  server three times on Android 11 and 16; red were known faults (#97, #121) and once Brave on Android 11, green when repeated, not explained (track F). The
  freeze seen once after a reset did not come back in six runs, its cause is unknown. The merged state has only unit tests until the run of `main`.
- 2026-12-27: Remote control: a tap also counts in Android's file dialog (#58). All 31 jobs green on Android 11 and 16; the combination with #83, #106, #114 and
  #115 is judged by the run of `main`.
- 2026-12-27: The editor knows a kiosk of apps and websites, also of a single website (#91); the tablet's side is #93. Every job green on Android 11 and 16 but
  two checks on 16: Google's launcher in front after a crash (#119).
- 2026-12-27: The job "Emulator" runs in three parts side by side: rules, lessons, setups (#94). The longest takes about 13 instead of 18 minutes. Each part three
  times on Android 11 and 16: 17 of 18 green, the red one is the known "the app comes back" (#128).
- 2026-12-27: A tablet that nobody restarts looks for apps and settings once a day: idle, on the charger, in a network that costs nothing; after a week
  without that on battery as well (#103). All 29 jobs green on Android 11 and 16. Not tested: a real night on a real tablet.
- 2026-12-27: guppy.wi7.net is the only address of the website, the updates and the school server's source (#126). All jobs green on Android 11 and 16.
  Not tested: an update from the real address. goldfish-os #8 has to be there before the first release.
- 2026-12-27: Stop for everything new, by the maintainer. What is open is finished or closed first; then the simple way: a standard configuration, an editor and
  documentation of our own, a set-up for 100 tablets. The new look (#86, #132), the image script (#131) and the notes on phones (#76) are on main.
- 2026-12-28: Stocktake by the maintainer. Everything open went to `main` first, each with green unit tests, and one full run on Android 11
  and 16 then tests the sum: #135 (every tablet is emptied after signing out, contains #105, #108, #119, #128), #127, #90, #93, #96 (contains
  #100, #102, #117, #118), #120 (contains #107, #113, #116), #133, #104, #111, #70, #95, #134, #137, #130. Closed as not needed now: #55, #56,
  #110, #112, #123, #125.
- 2026-12-28: No desktop mode, no taskbar and no top bar of our own (#137). Guppy shall feel like Android; Android's own bar is to be filtered,
  and what Guppy rebuilds although Android has it goes as soon as that works.
- 2026-12-28: The switches of the set-up (remote control, notifications) become extras that can be added later; this replaces the rule of #67.
  Viewing must work without them. Set up by QR code alone is a full way; the cable adds the switches and the dark design of other apps.
- 2026-12-28: A tablet without `android.json` gets the standard list: Brave, eight basic apps, LocalSend; `add` and `remove` change it (#133).
- 2026-12-28: Room and number as in Goldfish: in the QR code or over USB, counting up by itself, otherwise asked at the first start. Later a
  finished tablet sets up the next ones over Wi-Fi, without ADB.
- 2026-12-28: Until the maintainer's signing key exists the website offers a preview app with a throw-away key. The permanent key has to come
  before the first real use, and preview tablets are reset then.
- 2026-12-28: Several users on one tablet are allowed, as in Goldfish OS; this replaces "No local users beside Guppy's". "Schule" is
  the standard user, without a password and emptied; an admin adds others. With more than one the tablet asks at the start who signs in.
  A trial decides between Android users and accounts of our own (A).
- 2026-12-28: Looking at a pupil's screen must work without the accessibility service, the most important function for the maintainer.
  Shown with a small owner app on Android 11 and 16, also after a restart; while Android hides the note "Fernansicht aktiv", no picture
  goes out (F). The service stays for remote control and for the picture of a monitor.
  What a device owner can do alone: [LOCK-TASK.md](LOCK-TASK.md).
- 2026-12-28: Exactly one allowed app or website opens by itself, whoever chose it. Other browsers are hidden only at the
  next reset, never while somebody uses the tablet; an app the school names itself is never hidden.
- 2026-12-28: The start screen gets one card with person, device, sign-in and "Melden" instead of date and fish head (phone: full width;
  tablet: drafts). Single-colour icons can be preset with `themed_icons` (#145).
- 2026-12-28: Fossify's music player and keyboard are to join the standard list. The keyboard needs a small patch: it starts in English.
  The music player did not play files opened from "Downloads" in the emulator; the maintainer tries it on a device.
- 2026-12-28: No mirror services (Aptoide, Aurora, APKPure). Apps come from F-Droid, a fixed address of the publisher, the school server
  or as a website. Google's own way (Android Management API) is a possible later stage: only for providers with customers, and Google's
  app would manage the tablet instead of Guppy.
- 2026-12-28: First full run of the sum (52191152126): about a dozen causes, repairs in #136, #142 and F's pull request. Most serious and open: on
  Android 11 nothing written to a network drive arrived, without a message.
- 2026-12-28: No permanent lock task. Guppy is the launcher and does not show Android's settings; bar, notifications and quick settings are
  Android's own. Lock task only for the lock page, "only certain apps" and exams. Guppy closes the ways that lead past the launcher into
  Android's settings; a small gap that is left is reported (F).
- 2026-12-28: The launcher behaves like native Android. "All apps" always lists all apps, a new app appears there by itself. On the start
  screen stands only what somebody put there. The switch `all_apps` goes out; limiting apps is done with "only certain apps".
- 2026-12-28: "Show on projector" may open Android's settings on Android 11 to 14 for at most five minutes, only while a teacher is signed in.
- 2026-12-28: Several users are real Android users as in Goldfish OS, further accounts without the pupils' restrictions (A builds it).
- 2026-12-28: Further accounts always have a password.
- 2026-12-28: Settings on Android 15 and 16: Guppy pushes them away when they come to the front; if that is not reliable without the
  accessibility service, our own bar stays there. Measured the same day: it works (back after 0.2 to 0.7 s, at most 1.1 s; 2 of 20 needed a second
  push), so Android's bar stays on all versions.
- 2026-12-28: Apps from the Play Store: a management of the school (Google Workspace, Jamf) is the other way, instead of
  Guppy. We explain it. Guppy on top of it is not built: too little of it would be left. At most the sign-in to the school's files, open.
- 2026-12-28: With a publisher's permission a school brings the file itself: APK, APKS, XAPK and APKM, by the school server or on one
  tablet (E, planned).
- 2026-12-28, decision: Guppy gets its own bar after all, on every tablet: Android's cannot be pulled down, the start screen draws the whole bar, in other apps
  the marks stand in Android's bar and Guppy's notifications and quick settings open from there. This replaces "Android's bar stays". Built and tried on emulators with
  Android 11 and 16 (`android/e2e/bar.py`), not on a real tablet, where makers draw their own bars. A teacher no longer reaches Android's own quick settings either.
- The permanent signing key is created by the maintainer, never by an agent.
- 2026-12-28: Everything that was being built is on `main`: new start screen (#153), Android's own bar with the settings led away (#163, the
  own panel is gone with #166), several users (#167), apps from a file without OBB (#160), search in F-Droid's apps on the website (#161),
  standard list and exam (#136), set-up without the switches (#162), and their documentation (#164, #165). Full run 52237396552:
  Android 11 green at once, Android 16 with four red jobs that were green in one repeat. What stays open: [WORK-PLAN.md](WORK-PLAN.md).

## How the stages are tested without a tablet

| Stage | Digital test |
| --- | --- |
| 0, 1 | Unit and screenshot tests; Android emulator in CI as real device owner, including reboots; installer against a simulated tablet |
| 2, 3, 4 | The protocol as a pure JVM module, tested against the Python code of `goldfish-os`; emulator in CI |
| 5 | Local SMB and WebDAV servers |
| 6 | The server code of `goldfish-os` |
| 7 | Load test with simulated devices |

Only a real tablet can show: factory reset protection in the recovery menu, WebUSB with real
hardware, behaviour of the manufacturer's Android, Samsung DeX, a week of lessons.

- 2026-12-31: Two passwords, as in Goldfish OS. The admin password is for teaching, the main password for everything; what is about the
  place, the network, accounts or security needs the main password. A school server hands out no usable school key any more: a pupil tablet
  gets a certificate for its name, a teacher tablet opens the locked key once with the admin password. The page "Verwaltung" follows the same
  rule: reset and restart are for teaching, Android's settings are not. Nothing of it was tried on a real tablet.

## Stages

Requirement by requirement: [SPEC-CHECK.md](SPEC-CHECK.md).

| Stage | State |
| --- | --- |
| 0, 1 | built and digitally tested: 78 of 78 emulator checks on API 30 and 36, the web installer's code sets up the real, shrunk app. Once (9d356e1, API 36) a reset left files behind; the cause is unknown. Since then the reset checks and repeats for about 40 s, and the tablet stays closed if anything is left; 12 of 12 runs clean, five runs per version every night. The school Wi-Fi no longer goes missing after the setup on Android 12 and later (#21). Pupils cannot open Android's settings (#49: 291 of 291 checks on API 36, 274 of 274 on API 30, five runs each, 44 of 44 jobs). Open: real tablet; permanent signing key |
| 2, 3, 4 | on `main`; when a teacher watches or shows a screen, the app in use stays in front, and single pictures no longer fill the memory (#21, 236 of 236 checks on API 36 and 226 of 226 on API 30, five runs each). The classroom is tested on Android on both sides (#43, three runs each on API 30 and 36): teacher tablet 37 of 37 checks, effect of the blocks 44 of 44, traces of a pupil 40 of 40. Tablets are found on the network without being told an address, also after the network was gone (17 of 17 checks, three runs each on API 30 and 36, against Avahi). The pupil tablet passes 135 of 135 emulator checks on API 30 and 36, six runs each; the internet block measured over 400 rounds and 48 crashes of the app. If the block's own process dies, the internet is open for up to 5 s and the teacher sees it. Open: tablets with a second network such as mobile data (#53), choosing a file on a pupil's tablet by remote control (#58), real tablet, a room full of tablets |
| 5 | built and digitally tested: 182 of 182 emulator checks on API 30 and 36, six runs each; 224 restarts on API 36 without Android's lock screen. Open: real tablet, Windows server, Nextcloud, LernSax, saving from office apps |
| 6, 7 | on `main`: notes and lock page on a monitor (simulated, API 36; Android 11 hides that monitor from accessibility services), school server, QR setup. After it Guppy gives itself the screen picture and the access to files, a person can turn on the switch for remote control at any time in the device setup ([switches](SETUP-PROTOCOL.md#switches)) (45 of 45 checks of `qr.sh` on API 30 and 36, one run each with the newest page; Google's approval is open, [PLAY-PROTECT.md](PLAY-PROTECT.md)). Open: real tablet, real monitor, Samsung DeX, Android's own QR assistant, updates in the school network |

Known problems:

- "Meine Dateien": files a drive did not take are kept and shown until the person leaves; before a reset the tablet tries for 30 seconds,
  and says afterwards if something was lost. It does not yet try again by itself when the network is back; that follows.
- Seen once on Android 16: a change of the network crashed the app. Corrected (#71) from the crash report and Android's source; it could not be
  provoked, so no test proves the correction.
- Android 16 with Google's keyboard: whoever types on an attached keyboard in the first second after touching a field
  can lose the first letter, in the QR setup it was sometimes doubled. The on-screen keyboard writes those keys into the
  field itself, also while it is still being connected. Measured with injected keys on slow emulators: 7 of 50 times in
  a plain Android text field, 15 to 24 of 50 in ours, never on API 30, once in 160 times after 1.6 s or more. Not seen on a real tablet
  yet. The QR setup therefore shows the name of the tablet before it is taken; passwords can be made visible.
- Android 16 with Google's keyboard: on a tablet with a pen its page "Try out your stylus" can lie over a text field and
  swallow what is typed until somebody closes it; after a reset it may come again. Measured on an emulator, whose
  touchscreen also calls itself a stylus: 6 of 6 times, and 0 of 4 with Android's setting for handwriting switched off.
  Guppy does not switch it off, because pens in school are for handwriting; only the emulator test of the websites does.
- Android 11: Chrome opened about five seconds after a reset may close once; opened again it stays. A fault of Android,
  not of the app: it cleans up behind the emptied Chrome in that moment (`ProcessList.createAppZygoteForProcessIfNeeded`,
  NullPointerException, "start failure"). Seen in 1 of 60 rounds and once in CI.
- Android 11 itself restarted in one trial in the emulator (run 52141123068), twice: a `SecurityException` in its permission
  service the second time, no log of the first. No code of the app is in it. Not seen again in 60 rounds with a full log.
- 2026-12-28, decision of the maintainer: Fossify's music player replaces Gramophone in the standard list; he tries it on a real tablet. Known from the emulator
  (1.8.6, Android 16): it starts a song from "Music", but never one opened from "Downloads". By its source it needs the real path of a file and gives up when an
  app hands over only an address, so files of a drive should fail too (not tried). [DEVICE-TEST.md](DEVICE-TEST.md), line K.
- 2026-12-28, decision: no app is hidden or emptied while somebody may be using the tablet. The tablet's own apps for the same, and other browsers, go with the next reset.
- 2026-12-28, decisions: Honeydew (800 MB) is not delivered by default. Google's management is not explained any more; APKPure stands among the
  sources of apps with a note that the school decides and is responsible. The photo of white blossoms is the default wallpaper.
- 2026-12-28: "exam" was red once on Android 16 because the whole emulator stood still for four seconds. Guppy had closed the choice of pictures of
  Google Photos one second after it came (#194). The test does not count a standstill any more.
- 2026-12-28: "pupil" on Android 16 was red once in the full run: a page of the settings still in front 2 s after it was opened, right after a restart.
  Not seen again in 126 openings after a restart, cause not proven. Found on the way and repaired (#198): after the clock was set back Guppy did
  not see such a page at all (Android 15 and newer, without the accessibility service). The test now prints how long a page stood.
- 2026-12-28: LocalSend is named by the accessibility service ([LOCALSEND.md](LOCALSEND.md)). In the emulator its cover stands about 10 s.
- 2026-12-28: the proof of concept is closed. Last full run 52392215084 on main: 49 of 50 jobs green. The red one, "bar" on Android 16, looked for the
  marks 1.2 s after a tap; it waits now, and was green five times each on Android 11 and 16 (#200).
- 2026-12-31, open: Android 11 can show Android Auto instead of the start screen after a touch of "Home", once the design was switched between light and
  dark. Guppy begins and ends Android's car mode for that (`AndroidDeviceControl.setNight`). It seems that Android's home key sometimes keeps the car mode it saw
  in between; the log shows Android itself starting the car's home page. Seen in "two networks" on API 30: run 53050585642 and, the same page, a night run on main (52657707443).
- 2027-01-01, open: when a teacher tablet ends a class while it shows its screen, by a reset or the sign-out, `Classroom.end` sends the devices "off" and
  closes the connection at once, so "off" can get lost. A device then goes on showing until no teacher is connected to it any more; with one teacher
  only that is at once. Seen in "teacher" (run 53058434475), which ran across midnight, where the tablet is emptied for the new day.
- 2027-01-01: a reset took its cover off a monitor as soon as the app there had ended, while Android still showed the last picture of that app for
  about five seconds (run 53066796224, three of five on API 36). The cover now stays on the monitor until the reset has ended.
- 2027-01-01, open: a kiosk with one app opened the app, and the start screen came to the front once more 50 ms later and stayed there. Seen once in
  five in "pupil" on Android 16 (run 53066796224). The app opens with a touch.
- 2027-01-01, open: after a lock Guppy opens the app that was in front before, and can take one for it that is open on a monitor. Android mostly leaves that
  app on the monitor, but can also bring it to the tablet. Seen in "lessons" on Android 16 (run 53072332910, one of five).
- 2027-01-01: if the Keystore of Android fails for a moment, Guppy tries again before it makes a new key for the classroom; the certificate would not fit that one.
- 2027-01-01, open: once in 18 starts of the "Brave" test on Android 11 a tablet refused the teacher for a minute (run 53072332910). Cause not known; the
  test now keeps the log of the tablet.
- 2027-01-01, open: on a slow emulator with Android 16 the app stood still for five seconds while it waited for the emulator to draw (once, run 53072332910).
- 2027-01-01: on a slow tablet with Android 11 the keyboard that a reset wakes behind its cover could come back seconds later and lie over the
  button "Done" of the QR setup: a late answer renews the wish that Android's window remembers (recorded: `ImeInsetsSourceConsumer.requestShow`). The
  start screen now closes a keyboard when nobody is in a text field. On busy emulators it stayed open in 4 of 90 restarts before, and in 0 of 180 since;
  4 times it came and was closed.
- 2027-01-01: on Android 11 two letters typed after the start of a recording arrived in the wrong order in 2 of 11 runs of "lessons". The log shows
  that asking for the recording puts Google's keyboard to sleep and the next letter wakes it, before this work too; the test had sent six letters
  within a few milliseconds, which is the likely cause. It now types one after the other. Not seen on a real tablet.
- 2027-01-01: when LocalSend needs more than seven seconds to start, as once on the emulator with Android 16, the 15 seconds for its name run
  out. It then opens with the name it made up and gets the right one the next time it is opened. So decided in [LOCALSEND.md](LOCALSEND.md).
- 2027-01-01: when Guppy updates itself on Android 16, Android can start its start screen in the moment in which it deletes the old file of the app.
  That start fails inside Android, before any code of Guppy runs, and "the app has not crashed" in "setups" is red (run 53117358619, one of three). The
  new version ran 0.4 seconds later, with everything in place. Nothing to change in Guppy; the test stays as strict as it is.
- 2027-01-01: Google's YouTube app can hand a link on to Brave seconds after it has opened it itself. In the test "standard apps" the greeting of Brave then
  lay over the start screen and the music part was red (run 53125212015, Android 11). The test now ends YouTube before it goes on.
- 2027-01-01, word of the maintainer: the permanent signing key exists. Every tested change of the app on `main` becomes a testing version, stable
  ones are released by hand as in Goldfish OS ([RELEASING.md](RELEASING.md)). The first one, 2027.01.01.1719,
  was published on 2027-01-01 with the signature of `android/signer.sha256`. The preview is gone; tablets with one have to be reset. The second one,
  2027.01.01.1739, came by itself after a green CI on `main`. Emulators with Android 11 and 16 that were set up with the first updated themselves from
  guppy.wi7.net within a minute and stayed device owner (run 53180372273). Not tried on a real tablet; `release.yml` has never run.
- 2027-01-01: after about one start in 300 on Android 16 the tablet stayed closed ("could not be prepared") until somebody restarted it: Guppy had begun in
  the moment in which Android made the shared storage available, and could not read it. Cured with #210: the app starts anew and empties the tablet. Shown in
  the forced case on Android 11 and 16; by itself the fault did not come up in 260 starts with the repair. The version 2027.01.01.1719 still has it.
