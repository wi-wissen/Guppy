# Updates of Android itself

Every tablet installs Android's updates at night by itself, without any setting. The school sees in the device setup, in the
classroom and on the school server what is waiting, and can have it installed at once.

## What Android offers

From Google's documentation ([guide](https://developer.android.com/work/dpc/system-updates),
[SystemUpdatePolicy](https://developer.android.com/reference/android/app/admin/SystemUpdatePolicy)), read on 2027-01-01:

- A device owner sets a rule: a window every day ("windowed"), or at once ("automatic"). The download, the installation and the restart are
  Android's. Nobody is told when the restart comes, so there can be no countdown.
- Setting "automatic" installs at once what is waiting.
- If an update could not be installed in its window for 30 days, Android asks the person at the tablet. Changing the rule
  meanwhile does not extend that. Another, newer update begins the 30 days anew.
- No network, no space or a low battery are the usual reasons why a night passes without the installation.
- `getPendingSystemUpdate` says since when an update is waiting, and nothing about its progress. Guppy can only repeat what the update service
  of the tablet has told Android. So the page says "No update reported", not "up to date".
- The rule does not control Google Play system updates. They are installed with the next restart.
- A device owner cannot make Android look for updates.

**Makers** can handle this in their own way. Google says that some separate the download from the installation, and that a rule may then hold for
only one of them. Samsung has a page about it (KBA 1710) that could not be opened from here. By the excerpts of a search engine, Samsung installs
at once what is downloaded, but a person can pause the download. Not verified; the device test has a line for it.

## What Guppy does

| When | What |
|---|---|
| every night, 1:00 to 5:00 in the time of the tablet | Android's window. The reset of the new day is over by then, so nobody is signed in any more |
| the update waits for 3 days | as soon as nobody uses the tablet, outside of Monday to Friday 7:00 to 17:00 |
| it waits for 14 days | as soon as nobody uses the tablet, whatever the time |
| "Update now" | at once, for three hours at most, then it is the window again |

"Nobody uses it" means: the screen has been off for a while (Android decides that), nobody is signed in, no class is led, no reset is running,
and the battery has 50 % or more. If somebody takes the tablet, the window holds again; an installation that has begun goes on.
This way the tablets that are off every night do not reach the 30 days in which Android would ask somebody in a lesson, unless they
are never on and unused. What Android then shows could not be seen: an emulator has no updates.

"Update now" is for both, Guppy and Android. On the tablet a notice says that it will restart by itself. Teachers are asked before,
because the tablet cannot be used for some minutes.

## Warnings

- **No more security updates for this version of Android.** The dates are those of [endoflife.date](https://endoflife.date/android) (MIT licence), which speaks of
  Google's Android; a maker can stop earlier. They are in `shared/support/android-support.json`, in every build. The website offers the newest as
  `app/android-support.json`, and the tablets read that once a day. No device of a school asks endoflife.date. `scripts/android_support.py`
  makes both files. A version without a date gets no warning.
- **The security patch is more than six months old.** That says nothing about the reason.

## The fields

Short texts, all optional; what is not known is left out. A device with Goldfish OS sends none of them and shows its one version.

| Name | Example | |
|---|---|---|
| `image_version` | `Guppy 0.1.0` | as before |
| `image_state` | `current`, `loading`, `waiting` | of Guppy |
| `android_version` | `14` | |
| `android_patch` | `2026-11-05` | security patch of this tablet |
| `android_state` | `current`, `waiting`, `installing` | `installing`: it was asked for; nobody knows how far it is |
| `android_waiting_since` | `2026-12-30` | |
| `android_support_end` | `2026-02-02` | when Google's security updates end or have ended |

- **School server:** in `POST /v1/report`, beside the other fields of the inventory. A server that does not know them leaves them out.
- **Classroom:** in the message `state`, as the object `versions`.
- **Command:** `{"cmd": "update"}` as before, now for both.

## What is tested

`android/e2e/updates.py` on Android 11 and 16: a small program tells Android, as the update service of a tablet does, that an update is waiting.
The rule, the message, the classroom, "Update now", the restart and the catching up are then Android's own. **Not tested, because an emulator has no
updates:** that Android really installs in the window or at once, and what it shows after 30 days. See [DEVICE-TEST.md](DEVICE-TEST.md).
