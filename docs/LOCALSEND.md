# LocalSend: receiving works only while it is open, and where its name comes from

Measured on 2026-12-27 with LocalSend 1.19.1 from F-Droid on emulators with Android 16 and 11. The sender was a computer
that speaks LocalSend's protocol. A real tablet is still open. On Android 16:

| LocalSend is … | as Android comes | exempt from saving power¹ | exempt, and no app is frozen² |
|---|---|---|---|
| in front | receives | receives | receives |
| in the background for a moment | the connection breaks after 2 s | the request waits | the request waits |
| behind another app for 90 s | no answer | no answer | the request waits |
| behind the dark screen for 90 s | no answer | no answer | the request waits |

¹ `cmd deviceidle whitelist +org.localsend.localsend_app`, only by cable. ² also `cached_apps_freezer = disabled`, for all apps.
What a device owner can do by itself (`setUserControlDisabledPackages`) changed nothing.

On Android 11 nothing is frozen or cut off: LocalSend answered in every case, and the request waited, after 90 s behind
the dark screen as well. Whether accepting works there is open: the tap of the test on "Accept" had no effect, not even
with LocalSend in front.

In no case does the person at the tablet learn of a request: LocalSend does not come to the front and posts no
notification. A waiting request appears when somebody opens LocalSend. Guppy has no sign of it either, so it cannot
tell. Guppy therefore only says, once per session, that LocalSend has to stay open. It does not switch the freezer off.

## The name of the tablet

As on Goldfish OS, others see the name of the device ("r204-07"), and after signing in "mia.muster (r204-07)". LocalSend
makes up a name at its first start and keeps it in its own private settings; every reset clears it. There is no app
restriction, no intent and no command for it (read in the source of 1.19.1 and 1.19.2), so a device owner cannot set it.

The accessibility service of Guppy can. When LocalSend comes to the front and has not got the wanted name yet, a cover
says "LocalSend is getting ready", and below it Guppy does what a person would do: settings, device name, confirm, start
the server anew (a running one keeps the old name), back to the receive page. It is done only when the new name stands
there. The rules, in `localsend/`:

- Things are found by their place, never by their text, which is in the language of the tablet. If a new version of
  LocalSend looks different, nothing is tapped.
- After 15 seconds it stops, closes what it has opened (2.5 seconds at most), and the cover goes in any case. On the
  emulators the cover stood there for 4 to 9 seconds if LocalSend was running already, and 8 to 17 at a cold start, mostly
  about 10. Guppy's own waits are little more than one second of that; how long it takes on a real tablet is open. After three failures LocalSend is left alone until the next reset or until somebody
  else signs in.
- If files were shared to LocalSend or a transfer has a page open, nothing is touched. It is tried again when LocalSend
  comes to the front the next time. As long as LocalSend stays on its page for sending, it keeps the old name. LocalSend looks for shared files only after its server
  has started, so Guppy waits for the server and a moment longer first.
- Whoever changes the name later keeps the change until the reset or the next sign-in.
- "Fernansicht aktiv" stands above the cover, and a block, the lock page or another app ends it.

**Without the accessibility service LocalSend keeps the name it has made up.** The service is switched on by the setup
with the cable; after a setup with the QR code only by hand.

What the network sees is checked by `android/e2e/localsend.py` with LocalSend's own protocol, on Android 11 and 16.

## What LocalSend would have to change

Texts for two feature requests. They have not been sent; that is for the maintainer to decide.

> **Android: show a notification for an incoming request while LocalSend is in the background**
>
> On Android, a request that arrives while LocalSend is not on the screen goes unnoticed. The receive page is opened
> inside the app, but the app does not come to the front and posts no notification. On Android 16 the system also
> freezes the app and cuts it off from the network shortly after it leaves the screen, so the sender gets a timeout
> or a broken connection.
>
> Tested with 1.19.1 (F-Droid) on an Android 16 emulator, sender on the same network:
>
> - A few seconds after switching to the home screen: the request arrives, nothing is shown, the connection breaks after about 2 s.
> - After 90 s in the background or with the screen off: the TLS handshake times out. Opening LocalSend while the sender still waits makes the request appear, and accepting it works.
>
> Two changes would help:
>
> 1. Post a notification with high importance for a waiting request, with "Accept" and "Decline", opening the receive page on tap.
> 2. Optionally keep a foreground service running while the receiver is on, not only during a transfer. Then the app is neither frozen nor cut off. As it costs battery and shows a permanent notification, a setting that is off by default seems right.
>
> The use case is a classroom with shared tablets: a teacher or another pupil sends a file while the receiver works in another app.

And the second:

> **Android: let a device manager set the alias (managed configuration)**
>
> On shared tablets in schools every device should appear under its own name, for example "r204-07". LocalSend creates a
> random alias at the first start, and after the app data is cleared for the next pupil it creates another one. A device
> manager has no way to set it.
>
> Android has a standard for this: an app declares its settings in `res/xml/app_restrictions.xml` (manifest entry
> `android.content.APP_RESTRICTIONS`) and reads them with `RestrictionsManager.getApplicationRestrictions()`. Every device
> manager can then fill them in.
>
> One string, `alias`, would be enough: if it is set, it is used instead of the random name, and a change
> (`ACTION_APPLICATION_RESTRICTIONS_CHANGED`) is taken over. Nothing changes for anybody else.
