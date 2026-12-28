# Four patches for Fossify Keyboard

Against `FossifyOrg/Keyboard` 84fc7c68ea811ede381806cec40d5ba9dc473275 (after 1.9.1), to be applied in this order. Built and tried in emulators with
Android 11 and 16. **Nothing of this has been offered to Fossify; that is the maintainer's decision.**

## 0001 Use the system languages to choose the default keyboard language

> Until the user chooses a language, the keyboard is an English QWERTY one, except for Russian. Now it takes the layout of the first system language that has
> one, for example German with its umlaut keys on a German device. English stays the default if there is none (also for French in Canada and Switzerland,
> which do not use AZERTY).
>
> Note: users who never chose a language get the layout of their system language with this update.

## 0002 Add a managed configuration to lock the settings

> For managed devices, for example shared tablets in schools: administrators can set `settings_locked`. The settings button and the button to manage the
> clipboard are gone then, and the screens of the app close at once. Without a managed configuration nothing changes.

## 0003 Follow the light or dark mode of the system by default

> On Android 11 and older, without dynamic colors, the default theme was always dark. Now it follows the system until the user chooses colors. The defaults are
> only overridden in this app; perhaps you prefer the same change in Commons for all apps.
>
> Note: users who never chose colors get a light keyboard in light mode with this update.

## 0004 Do not show the clipboard content in password fields

> The preview of the clipboard above the keys also appeared in password fields, where others may look at the screen.
