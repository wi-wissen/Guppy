# The arrangement of a tablet

`arrangements.json`: what a tablet hands to the editor of the website (`docs/SETUP-PROTOCOL.md`, "The arrangement of a tablet"). The tablet
writes `text` from `home`, `names` and `not_installed`, sign for sign. Whoever reads `text` finds `home` with the rules of `android.json`,
the names in `said` and the apps in `missing`. A `home` of `null` means that nobody has arranged anything.

`preset.json`: the start screen of a tablet that nobody has arranged. `apps` is what the tablet has, the list of the school in front;
`browsers` are those among them. The app (`apps/StartPreset.kt`) and the editor of the website give `home` for it.
