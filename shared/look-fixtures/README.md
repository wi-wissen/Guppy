# Fixtures for the appearance of a person

`looks.json` holds what can stand in the two small files in the root of a person's own drive, and what a tablet takes
from it. `:config` is tested against it, and `scripts/crosscheck-config.py` compares the cases of `.goldfish.json`
with the original, `goldfish_appearance.py` of Goldfish OS.

| File | Written by | Fields |
| --- | --- | --- |
| `.goldfish.json` | Goldfish OS and Guppy | `style`, `accent`, `wallpaper`, `mouse_speed`, `touchpad_speed`, `layout` |
| `.guppy.json` | Guppy | `version` (always 1), `wallpaper` (a picture that only Android has), `color` (`"#rrggbb"`, or `"wallpaper"`: taken from the picture), `themed_icons` (`true`: app icons as drawings in the colour, `false`: as the apps have them, left out: as the school has it in `android.json`) |

On Android `.guppy.json` wins, then `.goldfish.json`, then the school's `desktop.json`, then the default. The person can
write anything into both files. So they hold at most 4096 bytes, a value that is not valid is left out, and a file that
is not valid is empty.

- `wallpapers`: the ids that count as known in the cases.
- `look`: exactly the values that remain. A colour is written in small letters.
