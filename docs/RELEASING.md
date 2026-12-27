# Releasing Guppy

Only the maintainer releases a stable version. Everything here is prepared; the parts marked **once** wait for
the maintainer.

## Once: the signing key

Android accepts an update only with the signature of the installed app. If the key is lost, every tablet has
to be reset; if it leaks, others can publish updates. No Claude session and no workflow ever creates it.

On your own computer, with a JDK installed:

```sh
scripts/create-signing-key.sh ~/guppy-key
```

1. The script asks for a password (at least 16 characters) and writes `~/guppy-key/guppy-signing.p12`,
   encrypted with it, and `android/signer.sha256`, the public fingerprint.
2. Copy `guppy-signing.p12` to two offline media in different places. Put the password into your password
   manager, not next to the file. Try the copy: `keytool -list -keystore guppy-signing.p12`.
3. Commit `android/signer.sha256`.

A second run refuses to make another key.

## Once: GitHub

Do this **before** the key is stored in step 3: GitHub creates a missing environment by itself, without protection.

1. Settings → Environments: create `stable` and `testing`.
   - `stable`: required reviewer: you. Without one, the workflow stops before it builds. Deployment branches and tags: only tags `v*`.
   - `testing`: only tags `v*`.
2. Settings → Rules → Rulesets: a tag ruleset for `v*` that lets only you create, move and delete tags.
3. `scripts/create-signing-key.sh --upload ~/guppy-key` (needs `gh auth login`) stores the key as secrets of
   both environments: `GUPPY_KEYSTORE_BASE64` and `GUPPY_KEYSTORE_PASSWORD`.
4. Settings → Pages → Source: GitHub Actions, custom domain `guppy.wi7.net`. The website is published with the next change of
   `web/` on `main`, or by hand: Actions → Website → Run workflow.
5. On the same page, **"Enforce HTTPS" has to be on.** GitHub offers it once it has a certificate for the domain, up to 24 hours
   later. Without it, tablets may miss their updates after a change of domain, and somebody who opens the page with `http://` can
   neither connect a tablet nor make a QR code.

### Another domain later

Tablets ask `guppy.wi7.net` first and `wi-wissen.github.io/Guppy/` second (`guppyUpdateBase` in `android/gradle.properties`).
GitHub leads the second one to whatever domain is set, so tablets that are set up still find their updates.

1. Set the new domain in Settings → Pages, turn on "Enforce HTTPS", and run the workflow *Website* once: the update files name
   the address of the APK.
2. Put the new domain first in `guppyUpdateBase`, keep the `github.io` address, and release a version.
3. Print new QR codes: the old ones name the old domain, and Android loads the app from there.
4. Keep the old domain registered for a while, so that nobody else gets it. Nobody can give the tablets another app that way, but
   an old answer from there would keep them from updating.

Never rename the repository or its owner: the second address would be gone.

**Not verified:** that GitHub's redirect from `github.io` goes to `https://` at once. If it goes to `http://`, the app does not
follow it. Check it once after "Enforce HTTPS" is on: `curl -sI https://wi-wissen.github.io/Guppy/app/stable.json` must show
`location: https://guppy.wi7.net/app/stable.json`. Whether Android's setup assistant follows a redirect when it loads the app is
not known either; the QR code names the domain itself, so it does not need one.

## Once: Google's developer verification

Before the first stable release, register package name and fingerprint with Google. From 2027 on, Android refuses the
installation of apps that nobody has registered, in more and more countries. Steps, costs and what is still open:
[PLAY-PROTECT.md](PLAY-PROTECT.md#android-developer-verification).

## Once: the school server's cache

Before the first release, and again before every change of the update address, the maintainer takes over the matching change in `goldfish-os`
(draft [wi-wissen/goldfish-os#8](https://github.com/wi-wissen/goldfish-os/pull/8) for the first one). Its cache keeps updates of Guppy only for the
addresses it knows. Tablets that ask a new address first still update, but each one loads from the internet by itself.

## A release

| Channel | Tag | Version code |
| --- | --- | --- |
| `testing` | `v1.2.3-rc.1` | 1020301 |
| `stable` | `v1.2.3` | 1020399 |

```sh
git switch main && git pull
git tag -a v0.1.0-rc.1 -m "Guppy 0.1.0-rc.1" && git push origin v0.1.0-rc.1
```

The workflow *Release*:

1. checks that the tag is on `main`, runs the tests and builds the APK **without** the key;
2. for `stable`, waits until you approve the environment;
3. signs the APK, refuses any key but the one in `android/signer.sha256`, and creates the GitHub release with
   the APK, `SHA256SUMS` and a proof of origin;
4. publishes the website, which delivers the same APK from its own address: to the installer, and with
   `app/stable.json` and `app/testing.json` to tablets that look for updates.

Check a download with `sha256sum -c SHA256SUMS` or
`gh attestation verify guppy-0.1.0.apk --repo wi-wissen/guppy`.

A bad release is not replaced: fix it and release the next number. Android does not install a lower version.

## Without a release

`cd android && ./gradlew :app:assembleDebug` builds an APK with the debug signature of your computer. The
website offers "Choose APK file" as long as there is no release. Such a tablet has to be reset before it can
take a released version.
