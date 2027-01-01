# QR fixture

`codes.json`: settings as they stand in a QR code (`docs/SETUP-PROTOCOL.md`, "QR setup"), open (`"code": null`) and sealed, for one
tablet, with the room only and for the whole school, and for one that stays on the test version, each with its content. `password` is the admin password behind the hash in
`admin`, `mainPassword` the main password behind `main`. The web installer makes such texts, `QrSetup` in `:config` reads them; both are tested with this file. Everything in it is fake,
as in `../config-fixtures`.

Write the texts again after a change of the format: `cd web && GUPPY_WRITE_QR_FIXTURE=1 npx vitest run tests/qr.test.ts`
(the tests fail once, because they read the old file).
