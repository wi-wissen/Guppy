# The start screen and the Pixel Launcher

The model is the launcher of a Pixel tablet. Whoever knows Android finds everything where it always is. It is a model, not
a copy: what is complex and of no use in a school is left out, and this table says so.

Read in Launcher3, the open part of the Pixel Launcher, in the copy of LineageOS
([Trebuchet, branch lineage-22.2](https://github.com/LineageOS/android_packages_apps_Trebuchet/tree/lineage-22.2),
Android 15), mainly `res/xml/device_profiles.xml`, `res/values/dimens.xml`, `popup/`, `allapps/`, `touch/` and `folder/`.
Google's own additions are not open; those lines are from general knowledge and marked with *.

| | Pixel | Guppy | Reason for a difference |
| --- | --- | --- | --- |
| Grid | 6 × 5, icons 60 dp, names 14 sp, margins 120 dp (portrait 54 dp) | the same; fewer columns with large text, names on two lines | names of schools are long and must be readable at 200 % |
| Filled from | the bottom rows | the same | |
| Top left | date and weather* | a card: person, device, signing in or out, "Melden" | the school needs to know whose tablet it is; the date is in the quick settings |
| Dock | up to 6, without names, the same on every page | the same, with "Meine Dateien" and three apps, on teacher tablets the classroom | |
| A new tablet | a few basic apps* | the same: three in the dock, four on the page, everything else in all apps | |
| A new app | in all apps; on the screen too if the owner wants it* | in all apps only | only what somebody has put there stands on the screen |
| Dots | 6 dp, between pages and dock | the same, the current one longer | |
| Pages | follow the finger | the same | |
| Arrow to all apps | none | only with TalkBack, a switch, another aid or a keyboard | they cannot swipe up |
| Swipe up | all apps follow the finger, open from 30 % of the way or with a flick, can be turned back | the same | |
| Bar at the top | Android's | Guppy's own, with tablet, person, blocks and "Fernansicht aktiv" | decided on 2026-12-28; Android offers no place for it in its own |
| Swipe down | notifications | Guppy's notifications and quick settings together | |
| All apps | sheet with 6 columns, by name, letters at the side | the same; letters only when the list is longer than the screen | |
| Suggested apps* | a row above the list | none | would show what the pupil before used |
| Search | field on top; enter opens the first hit | the same, finds bookmarks and pages of the settings too; a connected keyboard types at once | no results from the web or from within apps |
| Keyboard on the screen | comes with a touch on the field (at once is a setting*) | with a touch | it would cover half of the apps |
| Back in all apps | the sheet shrinks to 90 % with the finger | the same from Android 13 on | Android 11 and 12 have no such gesture |
| Long press on an app | its shortcuts, at most four; app info, widgets, uninstall | its shortcuts, at most four | nothing may be changed; not in the kiosk |
| Long press on the empty screen | wallpaper and style, widgets, home settings | "Hintergrund und Stil", which opens "Darstellung" | |
| Folder | ground in the shape of the icons, the first four inside; opens in place with 3 × 3, name below | the same; two columns with large text | |
| Folder on the screen | made by dragging | given by the school in `android.json` | |
| Moving, removing, widgets | yes | none | the school arranges the screen, the same for everyone |
| Opening | the app grows out of its icon | the same, with the motion Launcher3 uses without rights of the system | |
| Closing | the app shrinks into its icon | Android's own motion for closing | needs `CONTROL_REMOTE_APP_TRANSITION_ANIMATIONS`, which only the system's launcher gets |
| Recent apps | part of the launcher | Android's own | the same permission |
| Icons | one shape, themed icons as a choice | the same shape for apps, bookmarks and Guppy's own pages | |
| Colours, dark | from the wallpaper or chosen | the same, see "Darstellung" | |
| Landscape, portrait | own margins and places | the same | |

What each line does is tested in `LauncherTest`, the gestures on Android in `android/e2e/run.sh`.
