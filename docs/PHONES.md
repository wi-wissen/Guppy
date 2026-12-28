# Phones instead of pocket calculators

The maintainer wants to propose Android phones to a school authority in place of pocket calculators: in maths only GeoGebra is open. Phones
without a SIM card are the target. This is a finding of 27 December 2026, no promise; nothing was tried on a real phone.

| Mark | Meaning |
| --- | --- |
| **[P]** | read in the original (link beside it), or in the code of Guppy, Android or GeoGebra |
| **[M]** | tried: GeoGebra's web app in Chromium at the size of a phone (411 × 850), Guppy on an emulator |
| **[S]** | only seen through a search engine |
| **[?]** | open or a guess |

## In short

1. **Lessons and class tests: realistic.** Guppy already restricts a tablet to one app and blocks the internet.
2. **Abitur: not today.** The rules of the federal states ask for a tool that cannot reach any network and switches into an exam mode by itself. No
   mathematics software is on the KMK's list yet, so GeoGebra is not either.
3. **How GeoGebra gets onto the phone is not solved.** There is no official file outside the Play Store that I could find. The web app is the best way
   until GeoGebra answers.
4. **Two gaps were found** that need work before phones are offered: the phone app opens inside the kiosk, and after a restart the kiosk does not come while another
   app is in front.
5. **After a restart a phone is open** until the teacher's device has seen it again. That is on purpose, and for a test it has to be known.

## What the rules ask

Which state it is about is not known yet. This holds for all of them:

- The states have common rules for the tools of the Abitur in maths, for simple calculators (WTR) and for modular maths systems (MMS, such as
  GeoGebra). There is one version [up to 2031 and one from 2032 on](https://www.iqb.hu-berlin.de/de/schule/sekundarstufe-ii/begleitendedokumente/) **[P]**. Both say:
  - While the tool is used, access to "Netzwerke jeglicher Art" and to files and programs that do not belong to it must not be possible.
  - A tool that can do more has to switch into an exam mode "individuell und netzwerkunabhängig".
  - It *may* in addition be switched centrally over a network.
- For 2032 the KMK checks tools at the request of their makers and [lists them](https://www.kmk.org/bildungsministerkonferenz/vertiefende-bildungsinhalte/bildungswege-und-schulabschluesse/gymnasiale-oberstufe-und-abitur.html). So far there are
  simple calculators; for MMS it says "MMS folgt" **[P]**.
- Class tests and final exams below the Abitur follow the rules of the state and the school **[?]**.

**The tension, as a fact:** Guppy's restriction comes over the school's network and ends with a restart. Taken literally, that is not the exam mode these rules
describe. GeoGebra's own exam mode is: it starts on the device and needs no network.

### Questions for the ministry or the school authority

1. Is a phone owned by the school allowed as a tool in class tests, in the exams of year 10, in the Abitur?
2. Is an MMS allowed, or only a simple calculator? Which exam mode of GeoGebra is accepted?
3. Is it enough that the internet is blocked and only one app opens, or must the radio be off? Who has to be able to prove it, and how?
4. May the teacher's device keep a connection to the phones during the exam?
5. What applies if a phone fails or restarts during the exam?

## GeoGebra

| Way | State |
| --- | --- |
| Official file | not found. The [download page](https://www.geogebra.org/download) sends Android to the Play Store **[P]**. Copies on other websites are not official and out of the question |
| Play Store with an account of the school | Guppy forbids adding accounts **[P]**, so not possible today. An account per phone would also mean work and personal data |
| Managed Google Play | needs an EMM registered with Google; Guppy is none **[P]** |
| **Web app as a bookmark** | works, see below |
| File from GeoGebra, served by the school's server | technically ready with #46; needs GeoGebra's permission or file. Letter below |

**Licence.** Free for [non-commercial use](https://www.geogebra.org/license); teachers and pupils in school are named. Installing on many devices and passing copies on are
allowed under the same condition **[P]**. Which app: GeoGebra recommends the *Calculator Suite* **[P]** (`org.geogebra.android.calculator.suite` **[S]**).

### The web app

- **Without a network:** after one visit it opened and calculated offline **[M]**. Symbolic calculation (CAS) offline was not proven.
- **After our reset** the storage of the window is empty **[P]**, so each start needs the network once. The storage could be kept: it holds no personal
  data unless somebody signs in or saves a file on the device **[?]**; then it would hold just that. Not a decision, only a finding.
- **Other servers:** the page also calls `www.googletagmanager.com`, `firebase.googleapis.com`, `firebaseinstallations.googleapis.com` and `cmp.inmobi.com` (consent to
  advertising). **With all four blocked it works, and no question about cookies appeared [M].** So the web filter should allow `www.geogebra.org` only.
- **Small screen:** plane, input and tools are usable in the pictures; the last tab of the bar is cut off **[M]**.
- Guppy's own window for bookmarks (#48) was tried by track F, see [Website or app?](#website-or-app).

### GeoGebra's exam mode in the web app

- From the menu it can be chosen (among others "Deutschland MMS Abitur", "Deutschland WTR Abitur", "Niedersachsen Abitur"), but then it asks for the *Safe Exam
  Browser* **[M]**, and [that exists for Windows, macOS and iOS](https://safeexambrowser.org/download_en.html), not for Android **[S]**.
- **With the address `https://www.geogebra.org/calculator?examMode=mms` it starts at once,** without that browser **[M]**. The code provides for this **[P]**. The type is fixed then.
  A clock runs, and "Assign" and signing in are gone **[M]**.
- **Leaving is recorded:** GeoGebra notes when its window loses the focus or the full screen, and shows it in the exam's log **[P]**.
- **After loading again without a network this address showed an empty page [M]**, although the ordinary one opened. So the restart of a phone in an exam ends
  GeoGebra's exam as well, and the work is gone.
- **The Android app** has the exam mode too: it [asks for the flight mode](https://help.geogebra.org/hc/en-us/articles/10469645779229-Exam-Mode) and pins itself to the screen **[S]**. Whether that works inside
  Guppy's restriction is open: pinning and Android's kiosk are the same mechanism **[?]**. It could not be tried without a legal copy.

### Website or app?

Compared by track F on 27 December 2026. The website was tried on emulators with a tablet's screen, not a phone's. GeoGebra's help and the Play Store could not be opened, so everything about the app
comes from excerpts of a search **[S]**, and nobody has tried it.

| | Website in Guppy's own window (#48, not merged) | GeoGebra's Android app |
| --- | --- | --- |
| **Without a network** | `/calculator` works after one visit **[M]**. The exam address `?examMode=mms` never does **[M]**. After a reset neither does **[M]** | the main tools work once installed; signing in, searching and saving online need the network ([download page](https://www.geogebra.org/download), [Play Store](https://play.google.com/store/apps/details?id=org.geogebra.android.calculator.suite)) **[S]** |
| **Exam mode** | the address opens it on Android 11 and 16; started on 16 it shows the green bar, "MMS Abitur" and the clock **[M]**. The menu lists it too, "Deutschland MMS Abitur" first **[M, Android 16]**; whether it asks for the Safe Exam Browser there, as in our own trial, was not tried | from the menu; asks for the flight mode ([help](https://help.geogebra.org/hc/en-us/articles/10469645779229-Exam-Mode), [blog of 2017](https://blog.geogebra.org/2017/09/exam-phones/)) **[S]**. Whether it offers MMS is open **[?]** |
| **Saving** | with #110 (draft) "Save to your computer" puts `geogebra-export.ggb` into the downloads **[M, Android 11 and 16]**; without it nothing is saved. On a pupil's phone the next reset deletes it. In "Nur bestimmte Apps" without "Meine Dateien" nothing can be saved, and a note says so **[M, with a test page]**. "Save online" without an account stays in the window and asks for a title **[M, Android 16]**; what comes after that was not tried | on the device without an account, online with one **[S]** |

**What follows for an exam:** the website needs the network at the start of every exam, because a pupil's phone is emptied at every start, and again if the page is loaded anew. For an exam in a room with poor
Wi-Fi only the app would do, and for that GeoGebra's permission is missing (see the letter below).

## An exam with Guppy: what is closed

Decision of the maintainer (27 December 2026): no lock of our own that outlives a restart, also not for exams. A device forgets blocks on purpose
and gets them again from the teacher's device, so that it can always be used.

| Way to help | State while one app is allowed |
| --- | --- |
| Other apps, browser, recent apps | closed: Android's kiosk opens only what is on the list **[P]** |
| Internet | closed by "Block the internet"; the school's network stays open, the classroom needs it **[P]** |
| Notifications, quick settings | Android's are closed. Guppy's own open there too, with the notifications of the allowed apps only and without a way out **[P]** |
| Assistant, Circle to Search | the search gesture is off in the kiosk **[P]**; the keys for it did nothing **[M]** |
| Android's settings, second user, safe mode, factory reset from the settings | closed always, also outside an exam **[P]** |
| Files, sticks, computer over USB, LocalSend | can be blocked from the classroom **[P]** |
| **Bluetooth, tethering** | settings are closed for pupils **[P]**. A headset or watch that is already paired stays connected **[?]**. *To do: a block "Bluetooth"* (device owner, `DISALLOW_BLUETOOTH`) |
| **Camera** | not in the kiosk as an app. *To do if wanted:* `setCameraDisabled` closes it for all apps |
| **Keyboard** | suggestions and the clipboard of the keyboard stay. GeoGebra brings a keyboard of its own; the text fields use Android's **[?]** |
| **Screenshots** | possible **[M]**; they stay on the phone until the reset, which removes them **[M]**. Android can forbid them (`setScreenCaptureDisabled`), but whether the teacher's view then stays black has to be tried first **[?]** |
| **SIM card** | the internet block covers mobile data too. **Calls and text messages** are to be forbidden on pupils' devices (#77, not merged); emergency calls stay, received messages too **[?]**: one more reason for phones without SIM |
| **Number field of the phone app** | stays open, see below: digits can be noted there **[M]** |
| **Recovery menu** | can empty a phone **[?]**. Guppy cannot prevent it; the phone disappears from the classroom |
| **A second, private phone** | nothing helps but looking |

**After a restart** the restriction is gone until the teacher's device has seen the phone again, and it stays gone if the phone is not in the school's Wi-Fi.
The teacher sees that the device was restarted (planned by track C, not built yet). The work in GeoGebra is lost, because pupils' devices are emptied at every start.
For a class test that means: whoever restarts is noticed, and the pupil's screen has to be looked at.

### Measured on a phone profile

One run each on an emulator (1080 × 2400, 411 × 914 dp), with a stand-in for GeoGebra and the kiosk of `android.json`. Commands over adb tried to open other things, which is more
than a finger can do. Android 11 and 16 **[M]**; where nothing else is said, both behaved the same.

- **Setup and start screen fit:** nothing lay beside the screen.
- **Closed:** home leads to Guppy's start screen; recent apps, keys for assistant, voice, search and camera, long press on home and power, power twice, notifications,
  quick settings, browser, Android's settings, web search, file dialog. Whether Android's sign for the assistant appears for a moment was not looked at.
- **Open: the phone app.** The dialler opened inside the kiosk. A pupil needs something that opens it, for example a telephone link in an app. Emergency calls are to stay
  possible (decision of 27 December 2026). So pupils' devices are to forbid outgoing calls and text messages (pull request #77, not merged). With both rules set **[M]**:
  - an ordinary number was not called, and 112 went through (to the emulator's simulated network, not to a real one);
  - the number field still opens, and so does Android's page for emergency calls. On Android 11 the tabs for favourites, call list, contacts and voicemail are there too; the
    contacts app itself did not open;
  - **for an exam this is a small notepad:** digits can be typed there. Whether they are still there after closing was not tried. Text messages can still be received if there is a SIM card.
  - Taking the lock screen out of the kiosk's permissions did not help: dialler and emergency page opened just the same on both versions. So Guppy keeps that permission,
    which it needs for a reason of its own.
- **Open: a screenshot** by the keys worked, three out of three. "Share" and "Edit" led to no other app **[M]**. The pictures lay in `Pictures/Screenshots`, and after the
  reset they were gone **[M]**. Until then an app that can open pictures could show them **[?]**; GeoGebra was not tried.
- **After a restart, Android 11:** the settings stayed closed ("disabled by your admin"), and the kiosk was there 34 seconds after the computer had begun to look.
- **After a restart, Android 16:** a command could open the settings at 12 seconds; Guppy came to the front at 24 seconds.
- **On Android 16 the kiosk of `android.json` did not come at all as long as another app was in front**, for more than a minute after the reset: Guppy starts it only when its own start screen is in
  front **[P]**. A pupil would first have to get another app open in those seconds. *To do:* Guppy should bring itself to the front when a kiosk begins (track A). That concerns tablets as well.
- **The emulator test for tablets** (`run.sh`) passed 274 of 274 checks on Android 11 and 290 of 291 on Android 16 at this size. The one failure is in the test: it looks for the gear of Android's quick settings, which it did not find on a phone.

### Layout, seen by track D

One run each on emulators on 27 December 2026 (411 × 914 dp on Android 11 and 16, 360 × 640 dp on Android 16), branch `claude/look-phones`, not merged:

- **Usable** upright and sideways, also with a camera hole or notch: start screen, quick settings, all apps, settings, sign-in, lock page, kiosk with one app. "Geräte-Einrichtung",
  "Display" and folders are covered by screenshot tests only. On that branch the texts say "Gerät" on small screens.
- **Sideways** the keyboard covers nearly everything while searching in "Alle Apps"; on the small phone no result is visible.
- **To be decided:** Android's phone and messages apps stand on the start screen and in "Alle Apps", because Guppy offers what is installed. Hide them on pupils' phones, or leave them?
- **Not tried:** a way to an emergency call from Guppy's lock page, an incoming call during the lock page, a phone at a monitor, foldables, makers' own systems.

## Setting up 30 phones

- **QR code:** the same as for tablets: one code for all, then the setup code, and the number. Remote control and notifications can be switched on later. The open point is the same too: Google
  must put Guppy on its list first ([PLAY-PROTECT.md](PLAY-PROTECT.md)). USB works without that.
- **Names:** a trolley is a "room", for example `mathe-01` to `mathe-30`. Nothing has to be built for it.
- **Every morning:** pupils' phones are emptied at every start; nobody has to sign in.
- **Data protection:** no SIM, no Google account, no personal data on the phone.
- **Words:** the texts of app and website say "Tablet" almost everywhere (about 40 lines in the app's German texts, about 150 lines on the website, in two languages). "Gerät" fits both.
  To be decided: change all of it, or only where a phone is really set up. Not before the maintainer wants to offer phones.

## Next steps

1. The maintainer finds out the state and asks the questions above.
2. The letter to GeoGebra. Without an answer the web app is the way.
3. Try the web app in Guppy's own window with `examMode` and with the web filter, on Android 11 and 16.
4. One real phone, before anything is promised.

## Draft of the letter to GeoGebra

> Sehr geehrte Damen und Herren,
>
> wir entwickeln Guppy, eine freie Verwaltung für Android-Geräte in Schulen. Ein Schulträger soll Smartphones ohne SIM-Karte anstelle von Taschenrechnern
> erhalten. Im Mathematikunterricht und in Klassenarbeiten soll darauf nur die GeoGebra Rechner Suite geöffnet sein.
>
> Die Geräte haben aus Gründen des Datenschutzes kein Google-Konto und deshalb keinen Zugang zum Play Store. Dazu haben wir drei Fragen:
>
> 1. Gibt es eine offizielle APK-Datei der Rechner Suite, oder können Sie uns eine mit Ihrer Signatur bereitstellen?
> 2. Dürfen Schulen diese Datei über ihren eigenen Schulserver oder über uns an ihre Geräte verteilen, kostenlos und nur für den Unterricht?
> 3. Funktioniert der Prüfungsmodus der App auf Geräten, die bereits auf GeoGebra beschränkt sind (Android „Lock Task Mode“)? Falls nicht: Ist die Web-App
>    mit dem Parameter `examMode` für Klassenarbeiten auf Android gedacht?
>
> Außerdem würde uns interessieren, ob Sie die Aufnahme in die Liste der Kultusministerkonferenz für das Abitur ab 2032 beantragt haben und ob das Android
> einschließt.
>
> Welche Daten überträgt die App, wenn niemand angemeldet ist? Für die Schulen wäre eine kurze Auskunft dazu hilfreich.
>
> Mit freundlichen Grüßen
