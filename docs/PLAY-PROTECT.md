# Request to Google: Guppy as an approved device policy controller

**Read this before sending.** Google's help page
["Approved Android Enterprise device policy controllers allowlist"](https://support.google.com/work/android/answer/16694822)
restricts custom device policy controllers to *commercial enterprise use*. Whether schools with a free, open-source app count as
that is open, and Google may refuse for this reason. Two more doubts:

- The rules exclude tools made only for monitoring. Guppy shows the screen of a pupil to the teacher. The request
  therefore says how pupils see it.
- In forums, developers report waiting for weeks or months, and some never heard back.

The page and the forums were read through a search engine only, in December 2026. Check the page, and where it takes
requests, before sending. Without the approval Android is expected to stop the setup by QR code and Knox; the setup over
USB is, by the same reports, not affected.

**Not in the first request:** the pull request that finds a tablet by its serial number needs `READ_PHONE_STATE`, which
Android demands for this even of a device owner (measured on emulators with Android 11, 14 and 16). In a forum, a developer reports that Play Protect let their app
through only after they had removed sensitive permissions. So it waits for Google's answer; the text for it is below, as
a comment.

Needed first: a signed release, so that package name and certificate are final. Fill in everything in `[brackets]`.

---

**Subject:** Request to add an open-source device policy controller for schools to the allowlist

Hello,

we ask you to approve our device policy controller for the provisioning of fully managed devices.

| | |
| --- | --- |
| App | Guppy |
| Package name | `io.github.wi_wissen.goldfish` |
| Signing certificate (SHA-256) | `[fingerprint from android/signer.sha256]` |
| Download | `[address of the APK]` |
| Source code | https://github.com/wi-wissen/guppy, GPL-3.0-or-later |
| Contact | `[name, organisation, e-mail address]` |
| Provisioning | QR code, `[Knox Mobile Enrollment]`, fully managed device only |

**What Guppy is.** Guppy manages tablets that belong to a school and are shared by its pupils. After every restart the
tablet is empty again: downloads, photos and the data of apps are deleted. The school's administrators choose the apps
and the Wi-Fi. Guppy is free of charge, contains no advertising and is not offered for privately owned devices.
`[number of schools and tablets]`

**Who agrees.** Only an administrator of the school can set up a tablet: it has to be reset, and the setup needs a code
from the administrator. The administrator can remove the management again on the tablet.

**Screen view by teachers.** A teacher can see and control the pupils' tablets in the classroom, as on the school's
computers. While somebody watches, the tablet shows "Remote view active" above every app, and "Remote control active"
while somebody controls it. Guppy sends no picture if it cannot show this note. The pictures go directly to the
teacher's device in the school network, encrypted, and are not recorded by Guppy.

**Sensitive rights and what they are for**

| Right | Purpose |
| --- | --- |
| Device owner | Rules of the school: no other accounts, no factory reset, only the school's apps |
| `MANAGE_EXTERNAL_STORAGE` | Deletes the files of the last pupil at every reset |
| Screen recording (`PROJECT_MEDIA`) | The teacher's view described above |
| Accessibility service | The teacher's help by remote control, the note that somebody watches, and leading pupils away from Android's settings. It is switched on by a person during the setup |
| `WRITE_SETTINGS`, `WRITE_SECURE_SETTINGS` | Text size and magnification; the accessibility service when the setup runs over USB |
| `QUERY_ALL_PACKAGES` | The start screen and the reset have to know the school's apps |
| VPN service | Blocks the internet on the tablet when the teacher asks for it. It forwards no traffic to anybody |

<!-- Optional second step: only if the version with the list of tablets is released. Leave it out otherwise.
| `READ_PHONE_STATE` | Reads the serial number once during the setup, so that a tablet finds its number in the school's own list. Not for calls or the phone number. The serial number is not stored and not sent; from Android 13 on the permission is given back when the app next ends, on Android 11 and 12 it stays |
-->

**Data.** We receive no data from the tablets: no analytics, no accounts with us, no server of ours that collects
anything. Tablets load updates from our website and apps from the addresses the school has chosen, and talk to the
devices and the server of their own school.

We are glad to answer questions and to change what does not meet your requirements.

`[name]`
