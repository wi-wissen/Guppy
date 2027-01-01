# Configuration fixtures

Valid and invalid configuration files. The Kotlin library (`android/config`) and the TypeScript check of
the web installer (`web/`) are tested against them, and `scripts/crosscheck-config.py` compares the shared
files with the original, `goldfish_config.py` of Goldfish OS.

**Everything here is fake.** Passwords are `example-…`; `locked_key` is encrypted with `example-admin-password`. The private keys (`*-test-only-key*`) were
generated only for these files, are public with this repository and must never be used in a school.

Keep the bytes: some files have a byte order mark, UTF-16 or CRLF line ends on purpose
(`.gitattributes` switches off every conversion).

## `expectations.json`

```json
{
  "format": 1,
  "files": [
    {
      "file": "invalid/network-short-password.json",
      "as": "network.json",
      "ok": false,
      "problems": [{ "line": 5, "code": "value", "en": "…", "de": "…" }],
      "goldfish": "same"
    }
  ],
  "packages": [
    {
      "dir": "packages/no-admin",
      "files": { "device.json": "device.json" },
      "wallpaper": null,
      "ok": false,
      "problems": [{ "file": "admin.json", "line": 0, "code": "missing_file", "en": "…", "de": "…" }]
    }
  ]
}
```

- `file`: path below this directory. `as`: the name to check it as.
- `ok`: `true` exactly when `problems` is empty.
- `problems`: in this order. `line` starts at 1; 0 means the file as a whole.
  `file`, `line` and `code` are binding. `en` and `de` are the texts of the Kotlin library, and for
  `"goldfish": "same"` those of Goldfish OS too; the web installer shows the same texts.
- `goldfish`: `same` (the original finds the same lines and texts), `stricter` (a deliberate difference,
  listed in `android/config/API.md`) or `none` (`android.json`, unknown there).
- `packages`: several files together. `files` maps the name on the tablet to the file in `dir`.
  `wallpaper` is the file staged as `wallpaper`, or `null`.

## Codes

| Code | Meaning |
| --- | --- |
| `encoding` | not UTF-8 (or UTF-16 with a byte order mark) |
| `empty_file` | nothing in the file |
| `syntax` | not valid JSON |
| `too_large` | more than 256 KiB; a picture of more than 20 MiB |
| `too_deep` | more than 64 levels of nesting |
| `version` | `"version": 1` is missing or different |
| `unknown_key` | a key the file does not have |
| `missing_key` | a required key is missing |
| `type` | wrong kind of value |
| `empty` | an empty text or list |
| `value` | right kind, not allowed value |
| `example` | still the value of the example file |
| `duplicate` | listed twice |
| `key_format` | the school key is not usable |
| `missing_file` | a required file or the picture is missing |
| `picture` | the picture is not JPEG or PNG |
| `unknown_file` | the tablet does not take a file of this name |
| `needs_server` | an app from the school server, but no `server.json` |
| `not_allowed` | right for Goldfish OS, not usable for a setup: `admin.json` with hashes, `classroom.json` with the public key |

## Changing them

Edit or add files, add the entry by hand (line and code first), then:

```sh
python3 scripts/crosscheck-config.py --goldfish ../goldfish-os   # shared files against the original
cd android && ./gradlew :config:test                             # all files against the Kotlin library
cd web && npm test                                               # all files against the web installer
```
