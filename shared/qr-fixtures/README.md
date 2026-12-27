# QR fixture

`sealed.json`: a configuration sealed for the QR setup (`docs/SETUP-PROTOCOL.md`, "QR setup"), with its setup code and
the content. Its list of tablets has the serial numbers EXAMPLE09 and EXAMPLE10 (room r204) and EXAMPLEA1 (r205-a1). The web installer makes such texts, `QrSetup` in `:config` opens them; both are tested with this file.
Everything in it is fake, as in `../config-fixtures`.

Write it again after a change of the format: `cd web && GUPPY_WRITE_QR_FIXTURE=1 npx vitest run tests/qr.test.ts`
(the first test fails once, because it reads the old file).
