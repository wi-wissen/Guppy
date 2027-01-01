# Releasing Guppy

| | `testing` | `stable` |
| --- | --- | --- |
| Comes from | every change of the app on `main`, once CI on `main` is green | a run of *Release* that the maintainer starts and approves |
| Is | only on the website | a tag `v1.2.3`, a GitHub release, and on the website |
| Version | `2027.01.01.1713`: day and number of the commit | `1.2.3` |
| Version code | commits on `main` × 10 | the same + 1 |

Both are signed with the same key. The version code grows over both, so each newer app replaces each older one, whatever the channel.

Tablets look for updates in `app/stable.json` and `app/testing.json` on the website. A tablet is on `stable` unless `updates` in its
`device.json` says `testing`. **As long as there is no stable version, `stable.json` names the testing version**, so that every tablet
gets updates. With the first stable release these tablets move to it by themselves.

## A testing version

Nothing to do. *Website* builds the app without the key, signs it in a job that runs nothing else, and publishes it. It leaves the app that
is there if

- the app has not changed: documentation, tests and the website do not count (`scripts/app_source.py`);
- the app of this commit has no green run of CI on `main` yet. When that run ends, *App for testing* starts *Website* again.

A commit on `main` with `[skip ci]` starts neither. Then start *CI* on `main` by hand (Actions → CI → Run workflow).

## A stable release

Only the maintainer.

1. Actions → *Release* → *Run workflow*, branch `main`, version such as `0.1.0`. It takes the newest commit of `main`, and stops if that app has no
   green run of CI on `main`.
2. After the build: *Review deployments* → `stable` → *Approve*.

The workflow signs the app, makes the tag and the GitHub release with the APK, `SHA256SUMS` and a proof of origin, and publishes the
website. Check a download with `sha256sum -c SHA256SUMS` or `gh attestation verify guppy-0.1.0.apk --repo wi-wissen/guppy`.

A bad release is not replaced: fix it and release the next number. Android does not install a lower version.

## Once, by the maintainer

**The key** exists, its fingerprint is in `android/signer.sha256`, and every signature is compared with it. If the key is lost, every tablet has to be
reset; if it leaks, others can publish updates. So: two offline copies of `guppy-signing.p12` in different places, the password in a
password manager and not next to them. No session and no workflow ever creates a key; `scripts/create-signing-key.sh` refuses a second one.

**GitHub:**

1. Settings → Environments → `testing` and `stable`, both with *Deployment branches and tags*: only the branch `main`. `stable` also with
   *Required reviewers*: you. Without one, *Release* stops before it builds.
2. In both, the secrets `GUPPY_KEYSTORE_BASE64` and `GUPPY_KEYSTORE_PASSWORD`. `scripts/create-signing-key.sh --upload DIRECTORY` does that (needs
   `gh auth login`).
3. If there is a ruleset for the tags `v*`: it may forbid to move and delete them, but not to create them, because *Release* does.
4. Settings → Pages → Source: GitHub Actions, custom domain `guppy.wi7.net`, and **"Enforce HTTPS" on**. Without it, somebody who opens the page
   with `http://` can neither connect a tablet nor make a QR code.

**Before the first stable release:**

- Register package name and fingerprint with Google: [PLAY-PROTECT.md](PLAY-PROTECT.md#android-developer-verification).
- The cache of the school server has to know the address of the updates, `guppyUpdateBase` in `android/gradle.properties`
  ([goldfish-os#8](https://github.com/wi-wissen/goldfish-os/pull/8), `GUPPY_UPDATES`). Without it every tablet loads from the internet by itself.

## Until the key is stored

As long as the secrets are missing, *Website* offers a preview with a key that is made in the run and thrown away
(`scripts/sign-preview.sh`), and says so in a notice of the run. A preview is never updated, and its QR code works only until the next publish. **A
tablet with a preview has to be reset before it can take a signed version.** The first testing version replaces the preview on the website.

## An app of your own build

`cd android && ./gradlew :app:assembleDebug` builds an APK with the debug signature of your computer. With `?apk` at the end of its
address, `https://guppy.wi7.net/install/?apk`, the page of the installer takes an APK file. Such a tablet has to be reset before it can
take a released version.
