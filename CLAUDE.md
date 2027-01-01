# Guppy – Goldfish for Android tablets

The specification is `docs/SPEC.md` (German); it is the source of truth for scope and behaviour.
Current state and decisions: `docs/STATUS.md`. Who builds what: `docs/WORK-PLAN.md`. The interface between the web installer and the
app: `docs/SETUP-PROTOCOL.md`. Change it there first, then in both parts.

## Rules

- The maintainer's rules are at the top of `docs/WORK-PLAN.md`. Check every question against them before asking.
- Implement the stages in order, without waiting for a real tablet: the maintainer decided on
  2026-12-27 that everything is built and tested digitally first (unit, screenshot, emulator and
  interoperability tests). The acceptance on a real tablet comes at the end. Until then a stage is
  "built", never "accepted".
- Check a technique against current documentation before building on it. If something does not
  work as specified, report the finding and an alternative; do not silently change scope.
- One run of the tests without an unexplained red is enough before a merge. There are no night runs; repeats and the tests
  with the real apps run only by hand.
- Changes to the classroom protocol go to `goldfish-os` first, backward compatible, with a test.
- Keys, passwords and Wi-Fi data never go into the repository or into logs.
- Names, colours and icons come from Goldfish OS (orange #F5821F, amber #FFB000, navy #1B2B4B,
  light #F2F4F8).
- Code, comments, README and commit messages are English. Answer the maintainer in German,
  short and concrete. The UI is German and English.
- Only the maintainer releases a stable version.

## Layout

- `android/` Gradle project: `:app` (Compose app), `:config` (pure JVM: parsing and checks)
- `web/` web installer: Vite, Vue 3 (Options API, no `setup`), Tailwind 4, TypeScript, Tango
- `shared/config-fixtures/` valid and invalid configuration files both parts are tested against
- `branding/` logo
