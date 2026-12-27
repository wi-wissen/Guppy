# Tablets without Google

What Guppy can do on tablets without Google's apps, and whether [microG](https://github.com/microg/GmsCore) can replace them there. A
finding of 27 December 2026; **nothing in it has been tried out**, and nothing in Guppy changes with it.

| Mark | Meaning |
| --- | --- |
| **[P]** | read in the project's own source: microG's code (8 December 2026) and wiki (June 2026), code of LineageOS, of Android or of Guppy |
| **[S]** | read only through a search engine; the page is not reachable from the development environment |
| **[?]** | open or a guess |

## In short

- **Guppy itself needs nothing from Google.** Set it up **over USB**; do not count on the QR code.
- **microG only runs where the system lets it pass as Google's app.** On an ordinary tablet with or without Google it does not help.
- **Guppy can install microG today,** from a fixed address with its signer, but not keep it up to date by itself.
- **On the ordinary build a person has to finish it on every tablet:** two switches in microG and the exemption from battery saving.
- **Not known: whether Huawei's system lets an app become the device owner.** Without that Guppy does not run there. Only a device can show it.
- Tablets like these are outside [Google's developer verification](PLAY-PROTECT.md#android-developer-verification).

## Which tablets

| Tablet | microG | Setup of Guppy |
| --- | --- | --- |
| LineageOS, builds since 26 February 2024 | allowed for microG's official files only **[P]**; to be installed | USB. Its setup assistant contains no QR scanner and no management **[P]** (branch `lineage-24.0`) |
| CalyxOS, /e/OS, iodéOS, "LineageOS for microG" | comes with the system **[P]** | USB **[?]** |
| Huawei without Google | separate files with `-hw` in the name **[P]**. Which versions of EMUI and HarmonyOS accept them is reported differently **[S]** | open, see below |
| Other tablets without Google | only if the maker has built in the exception for microG **[P]** | USB **[?]** |
| Tablets with Google | cannot be installed beside Google Play services **[P]** | as always |

"The exception" means signature spoofing: apps look for Google's signature, and the system shows them that one for microG.

**QR code.** The six taps and the scanner are part of the setup assistant, not of Android itself. Providers of device management
contradict each other on whether tablets without Google have them **[S]**. USB needs neither.

**Huawei.** At least one provider of device management sets up HarmonyOS tablets over USB, another does not support them **[S]**. Huawei's own way
for companies is a management of its own **[S]**. HarmonyOS "NEXT" no longer runs Android apps **[S]**: neither Guppy nor microG is
possible there. Huawei tablets sold outside China were reported to keep an Android system (reports of 2023) **[S]**.

## Installing microG with `android.json`

It takes two apps **[P]**: *microG Services* (`com.google.android.gms`) and *microG Companion* (`com.android.vending`). A third one,
*Services Framework Proxy*, is rarely needed and Android 15 and newer refuse its normal installation **[P]**.

```json
{ "package": "com.google.android.gms",
  "source": "https://github.com/microg/GmsCore/releases/download/…/com.google.android.gms-….apk",
  "signer": "SHA-256 of microG's certificate" }
```

- Guppy's checks accept both package names, and the installation is the same as for every other app **[P]**.
- **No updates by themselves.** The version is part of the file name **[P]**, so there is no address that always leads to the newest file. The
  school would have to change the address, or host the files under a name that stays. microG recommends its own F-Droid
  repository **[P]**; Guppy's `"fdroid"` only knows f-droid.org **[P]**. *Possible addition: an F-Droid repository of one's own as a source.*
- **Order.** Apps that use push messages must be installed after microG **[P]**. Guppy goes through the list from top to bottom **[P]**, so
  microG belongs at its beginning. If an installation fails and is made up for later, the order is wrong.
- **Where microG comes with the system,** leave it out of `android.json`.
- **The reset leaves microG alone.** Guppy empties neither of the two package names **[P]**, so the settings below stay.

## What is left to do by hand

| Step (microG's instructions) | By hand | Could the device owner do it? |
| --- | --- | --- |
| Switches for device registration and push messages | ordinary build: off at first **[P]**; `-hw`: on **[P]** | no, microG offers no managed settings **[P]** |
| Permissions (location, phone, contacts, …) | yes | **yes**, `setPermissionGrantState`. Guppy does not do so today; for location Android has rules of its own **[?]** |
| Exemption from battery saving | yes | no. Over USB: `dumpsys deviceidle whitelist +com.google.android.gms`. The installer does not do so today |
| Restart | – | yes, Guppy can |
| Google account | not needed for push messages **[P]** | Guppy forbids adding accounts, for pupils as for teachers. That holds for microG as well **[?]** |

microG's page is not on Guppy's start screen **[P]**; an admin reaches it through Android's settings.

**What works then:** push messages fully; sign-in with Google and Firebase, among others, in part **[P]**
([list](https://github.com/microg/GmsCore/wiki/Implementation-Status)). Many school apps need none of it. So first try whether an app runs
without microG: each part that is left out is one less to maintain.

## Data protection

With push messages on, microG keeps a permanent connection to Google (`mtalk.google.com`) and registers the device once a day
(`android.clients.google.com`). It replaces identifiers such as the hardware address with random ones **[P]**. **So microG is not "without Google":** a school that
chooses such tablets for data protection should know that. Without the two switches these connections do not exist **[P]**.

## Legal part: facts only

This is no assessment.

- microG is under the Apache License 2.0 **[P]**; it allows use and distribution under its conditions. Guppy would not distribute it: the
  tablet loads it from microG's address.
- Google's terms for accounts and for its services apply to whoever uses them. **I could not read them here:**
  [Terms of Service](https://policies.google.com/terms), [APIs Terms of Service](https://developers.google.com/terms). Open question for someone who
  knows the law: may a school use Google's push service and accounts with a client that is not Google's?
- Google lets owners of uncertified devices register them for *its own* apps **[S]**. That is a different way from microG.

## How to test it

**An emulator can show** (image without Google's apps, `target: default`, Android 11 and 16):

1. Guppy runs without Google: setup over USB, classroom, reset, installing from F-Droid.
2. Guppy installs both microG apps from `android.json`, keeps them through a reset, and an admin reaches their settings.
3. What the device owner can do: permissions; whether adding an account is refused.

**It cannot show** push messages or sign-in: that image has no exception for microG.

**Only a device can show:**

1. LineageOS tablet: microG's own self-check after the installation by Guppy, push messages in one school app, also after a night with
   the screen off.
2. Huawei: `adb shell dpm set-device-owner io.github.wi_wissen.goldfish/.admin.AdminReceiver` after a factory reset. If that fails, everything
   else is settled. Then the `-hw` files, and whether Huawei's battery saving ends Guppy's connection to the classroom.
3. The first screen after a factory reset: do six taps open a QR scanner?

## Recommendation

1. Say "tablets without Google: over USB, not tested" on the website only after step 1 in the emulator.
2. Do not build anything for microG before a school asks for it. The first thing would be a source of its own for F-Droid repositories; it
   would also help apps other than microG.
3. Huawei only with a device in hand.

Sources: [microG's wiki](https://github.com/microg/GmsCore/wiki) ([installation](https://github.com/microg/GmsCore/wiki/Installation),
[signature spoofing](https://github.com/microg/GmsCore/wiki/Signature-Spoofing), [connections to
Google](https://github.com/microg/GmsCore/wiki/Google-Network-Connections)), [code](https://github.com/microg/GmsCore),
[LineageOS' setup assistant](https://github.com/LineageOS/android_packages_apps_SetupWizard). Only through the search engine:
[Esper](https://www.esper.io/blog/enroll-aosp-devices-on-esper) and [Applivery](https://docs.applivery.com/en/device-management/android/aosp/) on the QR code,
[ManageEngine](https://www.manageengine.com/mobile-device-management/harmonyos-device-management.html) and
[Hexnode](https://www.hexnode.com/forums/topic/can-hexnode-mdm-work-on-huawei-harmonyos-devices/) on HarmonyOS,
[9to5Google](https://9to5google.com/2024/06/24/huawei-harmonyos-next-android-apps-late-2024/) and
[GSMArena](https://www.gsmarena.com/harmonyos_next_wont_have_android_app_support-news-60561.php) on HarmonyOS NEXT,
[LineageOS](https://lineageos.org/Google-Play-Certification) on registering uncertified devices.
