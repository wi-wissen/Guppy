# The tablet on the projector: Miracast and AirPlay

A finding of 27 December 2026. Built since, **but never tried with a projector**: see [What is built](#what-is-built). The maintainer's projectors speak Miracast and AirPlay.

| Mark | Meaning |
| --- | --- |
| **[C]** | read in Android's code: Android 11 and 13 (SDK sources), Android 16 (AOSP as of March 2025) |
| **[G]** | read in Guppy's or Comet Cast's code |
| **[S]** | only the excerpt of a search was seen, not the page itself (the makers' sites cannot be reached from here) |
| **[?]** | a guess, only a real tablet can answer it |

## Result

1. **It depends on the tablet, not on Guppy.** Android has Miracast built in but switched off; each maker decides **[C]**. An app cannot add it: connecting needs a right only the system has (`CONFIGURE_WIFI_DISPLAY`) **[C]**.
2. **Teacher tablets: a tile "Auf Beamer zeigen"** in Guppy's own quick settings (track D). It opens the maker's page and is shown only where the tablet can do it. Android has no way for an app to open the bare choice
   of projectors; Samsung perhaps does.
3. **Pupils' tablets: no.** The teacher watches the pupil's screen in full on the teacher's tablet, and that one is on the projector. This needs no new right and no uninvited picture can appear.
4. **The reset has to end the mirroring.** Teachers share tablets, and otherwise the next person is on the projector. The name of a projector stays behind, see below.
5. **One collision:** Android does not mirror and record at the same time. "Bildschirm zeigen" from a teacher's tablet to the class and the projector exclude each other, see below.
6. **AirPlay: no.** Android cannot send it, and we should not build it.
7. **A cable stays the safest way** where the tablet gives a picture over USB-C. Not every tablet does **[?]**.

## Which makers

| Maker | Name | Source |
| --- | --- | --- |
| Samsung | Smart View. Not on every model: owners report it missing on a Galaxy Tab A7 Lite and a Galaxy Tab A8 (2019) | [Samsung](https://www.samsung.com/us/support/troubleshooting/TSG01001514), [A7 Lite](https://us.community.samsung.com/t5/Tablets/Galaxy-Tab-A7-Lite-Smart-View-Screen-Cast/td-p/3528111), [A8](https://eu.community.samsung.com/t5/tablets/sm-t290-screen-mirroring/td-p/1884917/page/2) **[S]** |
| Xiaomi | Cast | [Xiaomi](https://www.mi.com/uk/support/article/KA-11621) **[S]** |
| Huawei | Wireless Projection | [Huawei](https://consumer.huawei.com/en/support/content/en-us15866630) **[S]** |
| Lenovo | nothing reliable found for today's tablets | - |
| Google Pixel | **no Miracast**, only Google Cast | [Android Authority](https://www.androidauthority.com/google-pixel-rear-screens-not-compatible-3650053/) **[S]** |

**Before buying tablets, look at the exact model.** "Samsung" alone is not enough.

## Can this tablet do it?

There is no public question for it, and the maintainer wants it on as many tablets as possible. So the tile is there wherever **a page to open exists** (`resolveActivity` finds one that is open to apps), on
every maker's tablet. Whether that page finds projectors with Miracast, with Google Cast (Pixel) or both, only the page itself shows. Where there is none, the tile is missing and "Device setup" says why.

Two signs were tried as a condition first and dropped, because each would hide tablets that can do it: `FEATURE_WIFI_DIRECT` (Google Cast needs none) and Android's value `config_enableWifiDisplay` (whether Samsung sets it is unknown **[?]**).

## Which page

- `Settings.ACTION_CAST_SETTINGS` (public since Android 5): "a matching Activity may not exist" **[C]**. Android's own tile "Cast" leads there as well **[C]**.
- `android.settings.WIFI_DISPLAY_SETTINGS`: the older name, not public. As a second try.
- **Samsung:** users of kiosk software report `com.samsung.android.smartmirroring/.CastingActivity`; on some tablets it was not found ([SOTI](https://pulse.soti.net/community/thread/aebc2976-1f38-4064-b630-1259e8b1001c)) **[S]**. Undocumented, so it may break with any update, and it may
  refuse to be opened by an app **[?]**. Order: Samsung's page, Android's page, otherwise an explanation with Samsung's way (quick settings, "Smart View").

### Only the choice of the projector, nothing around it

Asked for because the tile comes down over every app and teachers share their tablets.

- **Android's own small dialog cannot be opened by an app.** It belongs to the tile "Cast" in Android's quick settings; that tile has no address to call, and the dialog's code works only with the system's right
  **[C]**. Building the list ourselves fails for the same reason: searching and connecting both need that right **[C]**.
- **Samsung:** `CastingActivity` may be exactly that dialog, since kiosk software shows it alone **[S]**. This is the best candidate, and the first thing to try on a real tablet.
- **Everywhere else** it is a page of the settings app. Guppy can fence it in: the tile opens this one page, and the accessibility service, which already leads pupils away from settings pages **[G]**, leads back as soon as another page
  of the settings appears, and at the latest after some minutes. Up to Android 14, if the settings of shared teacher tablets are closed too, they have to be opened for that time, because there the whole app is suspended **[G]**.

## Do our own rules stand in the way?

| Rule | Teacher's tablet | Pupil's tablet |
| --- | --- | --- |
| Settings closed (`SettingsGuard`) | open **[G]** | closed but for this one page, while a teacher is signed in **[G]** |
| `DISALLOW_CONFIG_WIFI`, `DISALLOW_CHANGE_WIFI_STATE` | not set **[G]** | set. Whether a maker's mirroring asks for them: **[?]** |
| Quick settings | open | closed with #52 (open pull request). **Until then the tile "Cast" is a way for pupils** where the tablet has it **[?]** |
| Lock task (kiosk, lock page) | not in ordinary use | the page would have to be on the list, for Android's page the whole settings app: not acceptable |
| Internet block (always-on VPN) | not on teacher's tablets | leads only public addresses away and does not lock the rest **[G]**, so Wi-Fi Direct should stay free **[?]**. For other VPN apps there are reports that Miracast fails ([OpenVPN](https://forums.openvpn.net/viewtopic.php?p=74111)) **[S]** |
| `DISALLOW_WIFI_DIRECT` (from Android 13) | not set | not set today. It is Android's rule against it, see the proposal |

**Does the school's Wi-Fi stay?** Android names it as a condition for makers that the radio holds the display and an access point at the same time **[C]**. So it should. How much slower the Wi-Fi gets, and whether the
classroom keeps its connection, only a real tablet shows. In a school with many projectors each one opens a radio connection of its own **[?]**.

There is also Miracast over the existing network (MS-MICE). Cisco writes that Android devices use only Wi-Fi Direct ([Webex](https://help.webex.com/article/kfdwufb/Wireless-sharing-with-Miracast)) **[S]**.

## Mirroring and our recording exclude each other

In Android 11, 13 and 16 **[C]**, `MediaProjectionManagerService`:

- when a wireless display is chosen, Android **ends a running recording**;
- when a recording starts, Android **ends the wireless display**.

What this means:

- **Teacher's tablet:** "Bildschirm zeigen" to the class records the teacher's screen. Pressed while the projector runs, the projector goes dark. Guppy should ask first: "Der Beamer wird getrennt."
- **Pupil's tablet on the projector:** as soon as the teacher looks at it live, the projector goes dark. One picture a second without a recording would still work **[G]**. One more reason against it.
- **Watching pupils from the teacher's tablet** records on the pupils' side only, so it does not disturb the teacher's projector **[C]**.
- Samsung's Smart View may behave differently from Android's own code **[?]**.

**Monitor:** Guppy opens nothing of its own on a second display, so a projector shows what Android gives it.

## What stays after the reset

| What | Android's own way | Samsung |
| --- | --- | --- |
| **The connection itself** | stays until somebody ends it. A restart ends it **[?]**; a reset without a restart does not **[?]** | the same **[?]** |
| **The projector's name and address** | Android remembers every projector once connected, in a file of the system **[C]**. Forgetting needs the system's right **[C]**, so Guppy cannot remove it | perhaps in the data of the Smart View app. Guppy could empty that app **[?]** |
| **The pairing of Wi-Fi Direct** | kept by Android's Wi-Fi **[?]** | the same **[?]** |

- **It says nothing about a person,** only which projectors this tablet has seen, for example "Beamer Raum 204". That is a known remainder, accepted for a school's tablet. The one gap: a projector at home would be named there too.
- **It may save the next person the PIN [?].** So the next person could reach a projector that asked for a PIN the first time. A teacher may; for pupils it is one more reason for "off".
- **The reset must cut the connection.** Any app may do that: Android asks for no right to disconnect **[C]**. Guppy selects the tablet's own screen again (`MediaRouter`, public), and if that does not work, starting a recording for a moment ends it as
  well **[C]**. The same goes for "Abmelden" and for the lock page of a teacher's tablet. Whether Samsung's Smart View follows either way: **[?]**

## Proposal

**Whoever is a teacher**, on a teacher's tablet or signed in on a pupils' one: a tile "Auf Beamer zeigen" in Guppy's quick settings. While it is connected the tile is lit and ends the mirroring with one touch. Before connecting, a short page of our own:

- "Alles auf diesem Bildschirm ist dann für die Klasse zu sehen, auch die Übersicht mit den Bildschirmen der Schüler und Benachrichtigungen."
- "Weiter" opens the choice of the projector.

As long as a wireless display is connected, "Bildschirm zeigen" asks first and names what ends.

As long as any second display is connected, the pupils' screens in the overview are covered, with the reason, until the teacher asks for them (with track C, who owns that page).

The reset, signing out and the lock page cut the connection. Closing the classroom page does not: a teacher who opens a presentation next still wants the projector.

**Pupils' tablets: off, and really off.** Set `DISALLOW_WIFI_DIRECT` from Android 13 on. On Android 11 and 12 only the closed settings and quick settings (#52) help. Nothing of Guppy's needs Wi-Fi Direct **[G]**. Does Samsung's Smart View respect the rule? **[?]**

**If a school wants it for pupils all the same,** a switch in `android.json` alone would be the wrong way: any pupil could then appear on the projector at any time. Better: the teacher allows it for one tablet and five minutes from the
classroom. That is a new command, so it goes to Goldfish OS first. The projector can help too: with a PIN shown on its picture nobody connects from another room ([Epson](https://files.support.epson.com/docid/cpd5/cpd52569/source/network/tasks/connecting_screen_mirroring_miracast.html)) **[S]**.
Not planned for now.

## AirPlay

- Android has no AirPlay sender. Real screen mirroring to AirPlay needs Apple's FairPlay handshake; Comet Cast rules it out for that reason (`docs/airplay-sender.md` there) **[G]**.
- Apps from the Play Store that promise it are closed source. They would record the screen, so they collide with the classroom in the same way.
- The projectors speak both, so Miracast is enough for Android; AirPlay serves iPads.

## Comet Cast

The maintainer's own project: [wi-wissen/CometCast](https://github.com/wi-wissen/CometCast), GPL-3.0-or-later, so it fits Guppy's licence. Read at `d6daf08` of 22 November 2026.

- **What it is:** one app that sends and receives screens, documents and links over WebRTC, for Android, Android TV, Apple TV, Windows, macOS, Linux and browsers.
- **It does not send Miracast or AirPlay from Android.** It "points to the system dialog instead". It can receive: Miracast on Windows and AirPlay through UxPlay, both written but not tried on real devices.
- **So a projector cannot show it by itself.** It needs a receiver at the projector: a PC, a stick with Android TV, an Apple TV, or a projector with a usable browser. In return it works on every tablet, Pixels too, over the school's network and without Wi-Fi Direct.
- **State, by its own words:** version 0.1 beta, no release yet; the Android app has never run on a device. As an app for Guppy tablets it would come from a fixed address or F-Droid once there is a signed release.
- **Collision:** it records the screen too, so only one of the two can run: Comet Cast or our "Bildschirm zeigen" **[C]**.
- **Worth a thought later:** Guppy already sends the teacher's screen to pupils' tablets. A PC with Goldfish OS at the projector can receive exactly that today, without anything new, if it is in the same classroom **[?]**.

## What only a real tablet can show

The emulator has no Wi-Fi Direct. With one Samsung tablet and one projector, about an hour:

1. Do the three signs above give the right answer? Does Samsung's dialog open from an app, and alone?
2. Does the classroom stay connected, and how fast is the Wi-Fi during mirroring?
3. "Bildschirm zeigen" while the projector runs, and the other way round.
4. Do the lock page and the cover appear on the projector?
5. A pupil's tablet with `DISALLOW_WIFI_DIRECT`: is Smart View closed?
6. After a reset: is the projector free, is it still in the list, and does it ask for the PIN again?
7. The same with the tablet the school really wants to buy.

## What is built

- `projector/Projector.kt`: whether the tablet offers it, which page opens, the name of the connected projector, and disconnecting.
- The tile in Guppy's quick settings, for whoever has a teacher's rights (`graph.rights.teacher`). With a projector it is lit, names it and leads to "Trennen".
- A page before it that says what the class will see, and that ends the connection while there is one.
- "Bildschirm zeigen" asks first and names the projector it ends. That any recording ends it is read in Android's code, not seen.
- The pictures of pupils are covered on every second display, by cable too, and while "Bildschirm zeigen" puts the page on the tablets of the class, until "Trotzdem zeigen". Names, seats and signs stay visible: without them nobody can lead the class at the projector.
- The classroom page leaves no picture in the recent apps, from Android 13 on.
- Pupils: `DISALLOW_WIFI_DIRECT` from Android 13 on, lifted while a teacher is signed in there and set again at every start.

- Where Android's settings are closed, only this page of them opens (`projector/OnePage.kt`), **and only while a teacher is signed in** (`graph.rights.teacher`). With a pupil or nobody signed in there is no tile, and Guppy opens the
  page in no other way. The restrictions stay in force. Guppy's accessibility service leads back from every other page, also from one reached from this page.
- **Without that service**, decided by the maintainer on 2026-12-28: Android 11 to 14 can open the settings only as a whole, so for these minutes all of them are open to the teacher, except what the restrictions close (Wi-Fi, apps, accounts,
  reset and more). From Android 15 on they are open without the service anyway.
- It closes when the picture is there, after five minutes at the latest, when the start screen comes, when the screen goes off, at the sign-out, with every lock, with a reset and a restart; with the service also when another app comes. If Guppy
  dies meanwhile, an alarm starts it again within about 20 seconds, and its start closes the settings.
- A tablet set up as a teachers' tablet has Android's settings open, as before.
- Samsung's page is an app of its own and comes first where it is there. Pages of other makers beside Android's are not named: no reliable source for them was found. A maker's app that answers to `ACTION_CAST_SETTINGS` opens as well.

## Next steps

1. The hour with a real tablet: also whether the page opens and stays on each maker's tablet, what its window is called there, and whether it closes when the picture comes. Before that nothing about it in the README or on the website.
