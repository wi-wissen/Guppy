# LocalSend: receiving works only while it is open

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

## What LocalSend would have to change

A text for a feature request. It has not been sent; that is for the maintainer to decide.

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
