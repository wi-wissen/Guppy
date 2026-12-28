# Samsung Knox Mobile Enrollment

Knox Mobile Enrollment (KME) installs Guppy on a Samsung tablet during its first start, without six taps and, for
tablets registered by the reseller, without a QR code. **Never tried:** it needs a Samsung account and a real tablet.
What is written here about the portal comes from search results of Samsung's documentation (December 2026), not from
the portal itself. The names of the fields may differ.

## What fits already

KME hands the "custom JSON" of a profile to the app in the same bundle as Android does with a QR code
(`PROVISIONING_ADMIN_EXTRAS_BUNDLE`), and adds fields of its own such as `kmeUri`, `username` and `password`. Guppy
reads only the field `guppy` and ignores the rest. The emulator test `android/e2e/qr.sh` opens the setup page with these
additional fields.

## Steps for the maintainer

1. Release a signed version ([RELEASING.md](RELEASING.md)). KME loads the APK from its address.
2. Create an account for the Knox Admin Portal at [samsungknox.com](https://www.samsungknox.com) and wait for the
   approval. KME itself is free of charge according to Samsung.
3. Get the sealed configuration: on the page `install/`, with room and number empty, create the QR code of the whole school, read it with any scanner, and copy
   the value of `guppy`. Keep the setup code. Scan it on your own device: the QR code holds the Wi-Fi password.
4. Create a profile for Android Enterprise, fully managed device:
   - EMM: "Other"
   - EMM agent APK: `https://…/apk/guppy-<channel>.apk`
   - custom JSON: `{"guppy": "<the copied value>"}`
   - system apps: leave them enabled
5. Tablets that no reseller has registered: allow QR enrollment in the profile and use the QR code of the portal.
6. Reset one tablet, connect it to a Wi-Fi with internet access, and go through the setup. Setup code, number and the
   switch for the remote control follow as with the QR code of Guppy.

## Unproven

- Whether "Other" accepts an app that is not on Google's list. In forums, people report blocks on Samsung tablets too, see
  [PLAY-PROTECT.md](PLAY-PROTECT.md).
- How long the custom JSON may be. A configuration has about 500 to 2,000 characters.
- Whether the portal passes the field on unchanged, and whether it wants the checksum of the signature.
- Whether Samsung's "Auto Blocker" gets in the way of the installation or of USB debugging. It is on by default since One UI 6.1.1.
