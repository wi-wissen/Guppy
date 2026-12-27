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

---

# Android developer verification

A second gate of Google, independent of the request above: Android checks at every installation whether a verified
person or organisation has registered the app, that is its package name and signing key. It concerns Guppy itself **and
every app that Guppy installs from F-Droid or a fixed address**. As of 27 December 2026.

| Mark | Meaning |
| --- | --- |
| **[G]** | read on Google's pages, including its community; who wrote it is said where it matters |
| **[C]** | read in the program code of Android 17 (`services.jar` of the emulator image 37.0, revision 8) |
| **[?]** | open or a guess |

## What is certain

- **When:** since 30 September 2026 for seven app stores in Brazil, Indonesia, Singapore and Thailand. The worldwide start
  is **January 2027**, first with the same seven stores, then "to all countries to cover all installation sources … over
  several months" **[G]** ([Google's blog, 19 November 2026](https://developer.android.com/blog/posts/android-developer-verification-2027)).
  No date for Germany or for apps outside the stores is named.
- **Which tablets:** every *certified* device from Android 8 on, so all tablets with Google Play that Guppy supports. The check
  comes with the Google Play services, not only with new versions of Android **[G]**. **Uncertified devices are outside the check**
  **[G]**: tablets without Google's apps, such as newer ones from Huawei or with a free system. Nothing in this section
  concerns them.
- **Without registration** an app can then be installed *and updated* only over ADB or after the "advanced flow", which
  a person starts in the developer options and which takes a restart and 24 hours **[G]**
  ([questions and answers](https://developer.android.com/developer-verification/guides/faq)). Neither suits a room of tablets.
- **ADB is exempt [G].** So the first installation of Guppy over USB stays possible.
- **Managed devices:** "Apps distributed through your organization store, on managed devices, won't need to complete the
  verification requirements since your IT admin has vetted them." Google recommends registering them all the same **[G]**.
- **What counts as managed:** a device "enrolled in Android Enterprise management. This includes fully managed or Work Profile
  modes through an EMM or MDM solution". Private apps "distributed to managed Android Enterprise devices are currently exempt"
  **[G]** ([help page](https://support.google.com/work/android/answer/17266330)).
- **September 2027:** Google's community team distinguished in August 2025: "Applications installed by EMM Device Policy
  Controllers (DPCs)" are exempt "indefinitely"; other applications on fully managed devices only "until September 2027"
  **[G]** ([announcement](https://www.androidenterprise.community/product-updates/google-play-update-new-layer-of-security-coming-in-2026-19)). The
  help page and the [overview of October 2026](https://www.androidenterprise.community/product-updates/android-developer-verification-for-private-android-apps-3115)
  no longer name that date, but do not withdraw it either.
- **It matters who installs:** asked about developers who install APKs by hand on managed devices, the community team answered in
  November 2026: "I believe you would need to register for developer verification or alternatively distribute via your
  EMM/MDM" **[G]** (below the same overview).

## What is open: does Guppy count as such a DPC?

**No page of Google answers this.** In favour: Guppy is the device policy controller of a fully managed tablet and installs the apps
itself. Against: all of Google's examples are products of EMM providers (Intune, Workspace ONE, SOTI), and a tablet with Guppy is
enrolled with nobody. Nor does a page say how the check recognises an exempt DPC.

**Android itself makes no exception for a device owner [C].** When an app is installed, `PackageInstallerSession` asks the
verifier if one is set up. The verifier is told package name, signature, the policy and whether the installation comes over
ADB, but not that the installer is the device owner. The same class does know device owners in another place, where it
decides whether an installation needs a question. The only exceptions in this part of the code are for updates of the
verifier itself.

This is the interface from Android 16 QPR2 on. On older versions the check has to work in another way, inside the Google Play
services; that code is closed too **[?]**.

So the decision lies with Google's app `com.google.android.verifier`. It could find out by itself whether the
tablet is managed. Whether it does, and whether it then accepts any device owner or only approved ones, is not known **[?]**.

| Way | State |
| --- | --- |
| Guppy over USB | exempt as an ADB installation **[G]** |
| Guppy's APK loaded by Android's assistant from the QR code or Knox | open **[?]**; besides, Google's list of approved DPCs applies there, see above |
| Guppy updates itself with `PackageInstaller` | open **[?]** |
| Guppy installs apps from F-Droid or a fixed address | open **[?]** |

In Google's community the maker of a hospital app asked exactly this in November 2026, for a device owner set over ADB that updates
itself. **Google has not answered.** Another member replied that such a tablet "should not be assumed to qualify" and that the
app should be registered **[G]**
([first thread](https://www.androidenterprise.community/android-enterprise-general-discussions-3/clarification-on-android-developer-verification-exemption-for-adb-provisioned-device-owner-devices-and-self-updates-via-packageinstaller-3221),
[second, without an answer](https://www.androidenterprise.community/android-enterprise-general-discussions-3/technical-clarification-android-developer-verification-2027-for-adb-configured-device-owner-and-private-apk-distribution-3235)).

## What Guppy needs

Plan as if there were no exemption. **Only the maintainer can do this, before the first stable release:**

1. Use the **existing Google Play developer account**. Google asks everybody who has one to manage apps outside the Play Store there
   as well; a second account in the Android Developer Console is not needed **[G]**
   ([overview](https://developer.android.com/developer-verification/guides)). If the identity in the account is already verified,
   that part is done **[G]**. Guppy does not have to be published in the Play Store for it.
2. Once the final key exists ([RELEASING.md](RELEASING.md)): in the Play Console open the page **Android developer
   verification**, click **Register package name**, enter `io.github.wi_wissen.goldfish`, click **Add key** and enter the SHA-256
   fingerprint from `android/signer.sha256` **[G]**
   ([steps](https://developer.android.com/developer-verification/guides/open-source-app-registration)). Google may ask for proof that the
   key is ours: an APK signed with it that contains a given text in the file `adi-registration.properties` **[G]**. The page then shows "Registered".
3. Send this question together with the request above:

   > Guppy is an open-source device policy controller for school tablets in Germany. It becomes the device owner of a fully
   > managed device, either over USB (`adb shell dpm set-device-owner`) or with Android's QR code provisioning. There is no EMM
   > server and no Android Enterprise enrollment. Guppy installs and updates the school's apps, and itself, silently with
   > `PackageInstaller`; some of these apps come from F-Droid or from the developer's own website. Your announcement says that
   > "applications installed by EMM Device Policy Controllers (DPCs) will be exempt from requiring developer verification
   > indefinitely". Does this include apps installed by a device owner like Guppy, and Guppy's own updates? If not, what
   > would be required, and from which date does it apply in Germany?

An open-source project may do this: Google's guide for apps in open-source repositories names the Play Console account expressly **[G]**.
The app is then linked to the person or organisation behind the account. Whoever builds Guppy themselves with
another key needs another package name or an own registration **[?]**.

## What the apps of the schools need

Registering is up to the developer of each app; neither the school nor Guppy can do it.

- **From a fixed address (GitHub and others):** the developer registers package name and key.
- **From F-Droid:** if F-Droid distributes the app with the developer's key, the same. If F-Droid signs it with its own key,
  the developer has to add that key as well **[G]**
  ([guide](https://developer.android.com/developer-verification/guides/open-source-app-registration)). F-Droid rejects the
  procedure and calls on developers to resist it
  ([open letter](https://f-droid.org/en/2026/02/24/open-letter-opposing-developer-verification.html)). So part of the F-Droid apps will probably stay
  unregistered **[?]**.
- **Fossify and LocalSend** are signed by their own developers on F-Droid, according to
  [F-Droid's pages](https://f-droid.org/en/packages/org.fossify.gallery/). So one registration by the developer covers F-Droid and every other
  source. No statement by either project on registering was found **[?]**.
- **Who is registered already** can be looked up, but not without an account: Google's
  [Status API](https://developer.android.com/developer-verification/guides/check-registration-status) answers for package name and fingerprint with
  `REGISTERED`, `NOT_REGISTERED` or `REGISTERED_WITH_ANOTHER_CERTIFICATE_FINGERPRINT` **[G]**. It needs a Google Cloud project of the
  maintainer. With that, the whole list of apps can be checked at once; it has not been done yet.
- **If there is no exemption,** such apps can no longer be installed or updated by Guppy once the check covers all sources. What is
  installed stays **[?]**. A way out would be installing over USB, or managed Google Play, which Guppy does not support.

## How to test it

1. **What Guppy does when Android refuses** (emulator, Android 16 QPR2 or later, possible now). Android has a command for it:
   `adb shell pm set-developer-verification-result <package> 1 2` makes the next check of this package fail. Then let
   Guppy install the app from `android.json`. Expected: "Android refused the installation" at this app, and the
   other apps go on. Guppy does not name the cause yet; that would be a small addition. The emulator tests run on Android 11 and 16, which do not have the command yet.
2. **Whether Google exempts Guppy** (real, certified tablet only, once the check applies to all sources in its country). Install the same
   unregistered app three times: by hand without Guppy, by Guppy after the USB setup, by Guppy after the QR setup. If the first
   is refused and the others are not, the exemption holds. Repeat it with an update of an installed app.
