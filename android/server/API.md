# `:server` – public API

Package `io.github.wi_wissen.goldfish.server`. Pure JVM: the tablet's side of the optional school server of Goldfish OS
(`goldfish-os/server`, protocol version 1, HTTPS on port 47110). Everything blocks: call it from a background thread.
The only exception is `ServerException` with a `ServerProblem`; its message holds no password, token or key.

**Without a school server nothing of this runs.** No `server.json` and no pairing: do not call it at all. If the server
cannot be reached, the tablet goes on with what it has.

## Pairing, report and settings

```kotlin
val sync = ServerSync(DeviceIdentity(deviceId, "r204-07"), connections, finder) // into the network of the school

// After the start with a random delay, and before looking for updates.
val result = sync.run(state, serverConfig /* server.json or null */, inventory)
save(result.state)                        // ServerState: encrypted, it holds the token. toBytes() / ServerState.parse()
result.problem                            // null, or why it did not work (server off, …)
result.updates                            // "stable", "testing" or null: the channel for this room
result.settings?.let { update ->          // changed files, checked with GoldfishConfig
    apply(update.files, update.wallpaper) // Map<ConfigFile, ByteArray>, ByteArray?
    update.adminPasswordHash              // crypt(3) hash for CryptHash.verify; null: keep the password you have
    update.mainPasswordHash               // the same for the main password, each for itself
    save(result.state.applied(update))    // only now: a failed attempt is repeated next time
}
if (result.reported) sync.hostCertificate(result.state, deviceKey.publicKeyLine, inventory)   // for the name of the report
```

`finder` is the app's search for `_goldfish-server._tcp` with `NsdManager`:

```kotlin
fun interface ServerFinder { fun find(timeoutMillis: Long): List<FoundServer> }
FoundServer(name, addresses, roles)       // TXT "name" (else the service name), IP addresses, TXT "roles"
```

By hand, in "Geräte-Einrichtung", without a school key:

```kotlin
val peer = sync.inspect("192.168.1.10")   // reads the certificate, sends nothing
peer.code                                 // "ABCD EFGH IJKL MNOP": the person compares it with the server's display
save(sync.pair(state, peer, mainPasswordOfTheServer))
```

## Sign-in

```kotlin
val account = SchoolAccount(state.pairing!!, connections)
when (val result = account.signIn(name, password /* CharArray, overwritten */)) {
    is SignIn.Active -> result.session
    is SignIn.PasswordDue -> result.session   // first password: ask for an own one, session.setPassword(new)
    SignIn.Wrong -> …
    is SignIn.Locked -> result.seconds
}
session.person                            // username, displayName, role (PUPIL, TEACHER, …)
session.drives()                          // NetdriveService "Schulserver" for :drives, with the same name and password
session.setPassword(new); session.changePassword(old, new)    // Changed, Weak(message), Wrong, Locked(seconds)
session.teacherCertificate(deviceKey.publicKeyLine)           // null: not a teacher, or no school key on the server
session.pupils(); session.resetPassword(pupil.id)             // teachers only
session.signOut()
```

For `:classroom`:
`TeacherPermission.WithCertificate(deviceKey, certificate.text, school.publicKey.line)`. The key is made anew for every
sign-in and stays in memory. The certificate ends at midnight, as does the session; after a restart both are gone.
A fixed teacher tablet uses the school key and needs none of this.

`ServerProblem.SIGNED_OUT` on any call: the session is over (midnight, password reset). Go back to the guest.

## Apps for the tablets

Needs a goldfish-os with `docs/ANDROID-APPS.md`; an older server has caches for laptops only, and nothing here helps.

```kotlin
val apps = SchoolApps(state.pairing!!, connections, finder)
save(state.withCaches(apps.caches()))             // remembered: a cache helps on a day the server is off
apps.reach(state.caches, room)                    // List<AppCache>: those that answer now, the own room first
    .first().get(url, etag, range) { sent -> … }  // SentFile: status 200, 206, 304, 404, 502, or 503 (ask again after retrySeconds)
apps.uploaded()                                   // the APKs of the school itself, null: the server cannot do that
apps.load(app, file)                              // with its size and hash checked
```

A cache is not trusted. Its certificate is vouched for by the school server, but what it sends has to be checked like a file
from anywhere (`:app`, `AppUpdater`). It hears only the SHA-256 of an address, because an address may hold a secret.

## Decisions

- The tablet trusts exactly one certificate, the one it was paired with, compared by its SHA-256 before a request is
  sent. There is no other check that could be switched off, no redirect and no proxy.
- With `server.json`, tablet and server prove to each other that they hold the pairing key, bound to the certificate.
  Two servers with the key: paired with neither.
- Settings: `network`, `desktop`, `netdrives` and `android` (one for the whole school), and `school_key` beside them, which becomes
  `classroom.json` with the public key and the locked one. The server never hands out the usable key. A file that is
  not valid stops the whole update; the tablet keeps its settings.
- `hostCertificate`: the server signs for the name of the last report. It answers 400 before the first one, then the tablet reports and asks once
  more. `NAME_TAKEN` (409): another device had the name in the last 14 days. `NO_SCHOOL_KEY` (404): try again later. The app checks
  what it gets (`HostCertificate.isValid`).
- `apps` and `rooms` mean nothing on a tablet. `admin` holds only hashes, so it is not among `files`: they come as `adminPasswordHash`
  and `mainPasswordHash` (`root_hash` beside the files), each when it has changed. Store it in place of the own hash and check it with `CryptHash.verify`, off
  the main thread. A hash `CryptHash` does not support is left out; the tablet then keeps the password it has,
  and `ServerState.keepsOldPassword` is true, for a notice in "Geräte-Einrichtung".
- An announced server change is followed only if the new server has the announced certificate and accepts the token.
- Channels: a fixed Goldfish OS version as channel means nothing to a tablet (`null`).

## Tests

`./gradlew :server:test` needs nothing. Against the real server code, on ports 47110 of 127.0.0.1 and 127.0.0.2:

```sh
GOLDFISH_OS=$PWD/../../goldfish-os GUPPY_INTEROP=required ./gradlew :server:test    # Python 3.12+, openssl, ssh-keygen
```

`TeacherCertificateTest` goes the whole way of a teacher: sign in at the original server, take its certificate and lock a
tablet of `:classroom` with it; a tablet of another school refuses it.
