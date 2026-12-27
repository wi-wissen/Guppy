# `:drives` – public API

Package `io.github.wi_wissen.goldfish.drives`. Pure JVM: the network drives of "Meine Dateien". SMB 2.1 to 3.1.1
(smbj) and WebDAV (OkHttp). Everything blocks: call it from a background thread. The only exception is
`DriveException` with a `DriveProblem`; its message holds no password and no file name.

```kotlin
// Sign in. Overwrites the password. Throws SIGN_IN if a server refuses it, or if no drive works.
val session = DriveSession.signIn(service, typedName, password /* CharArray */, DriveFactory.network(okHttp), "Netzlaufwerk")
session.user                      // "mia", for the start screen
session.drives                    // id, name, personal, problem (null: connected)

session.use(id) { drive ->        // counts as a transfer while it runs
    drive.list(DrivePath.ROOT)    // DriveEntry: path, isFolder, size (-1: unknown), modified
    drive.write(path, localFile, replacing = null)          // new file, EXISTS if there is one
    drive.write(path, localFile, replacing = entryAsOpened) // CHANGED if somebody stored it meanwhile
    drive.createFolder(path); drive.move(from, to); drive.delete(path)
}
session.open(id, path)            // DriveFile: read(position, …); a transfer until it is closed

session.signOut(timeoutMillis)    // waits for transfers; false: they need longer, the session goes on
session.abort()                   // at once: drives locked by the teacher, or the tablet is reset
```

`DrivePath` checks every name; `DrivePath.parse(path.toString())` is the form for document IDs:
`"<drive id>:<path>"`.

`AccountLook` and `GuppyLook` in `:config` read and write `.goldfish.json` and `.guppy.json` ("Darstellung") of the
drive with `personal`: `AccountLook.parse(bytes, wallpaperIds)`. Read at most `MAX_BYTES + 1` bytes of each.

## Decisions

- A password a server has refused is tried on no further drive (accounts lock after a few wrong attempts).
  A drive that cannot be reached does not stop the others.
- SMB is always signed, and encrypted where the server can. A session as guest counts as a refused sign-in.
- A file is stored completely or not at all: SMB writes `.~guppy-<uuid>` and renames it, WebDAV sends one PUT
  with its length and `If-Match` or `If-None-Match`.
- Deleting a folder never deletes what a link in it points to. Of a Windows junction or symbolic link only the link
  goes. Samba shows a symbolic link as a plain folder; it is known by the numbers of the folders, and deleting it is
  `DENIED` while its target is not empty, as is deleting a folder that such a link beside it points to.
- WebDAV signs in with Basic and follows redirects on the same server only, so the password goes nowhere else.
  `dav://` sends it readable for everyone in the network, as in Goldfish OS. Show a hint at the sign-in when a
  drive of the chosen service has `url.startsWith("dav:")`; the installer warns too. On Android, `dav://` also needs
  `usesCleartextTraffic`.
- Not supported: WebDAV with Digest, Kerberos, DFS links to other servers.

## In the app

- `INTERNET` permission. R8 needs `-dontwarn` for `javax.el.**`, `org.ietf.jgss.**`, `sun.security.x509.**` and keeps
  for BouncyCastle; check with a release build.
- `DocumentsProvider`: reading through `StorageManager.openProxyFileDescriptor` and `DriveFile`; writing into a file
  in `cacheDir`, uploaded with `write` when the app closes it. On `CHANGED`, store it beside the other as
  "Name (2)" instead of losing either.

## Tests

`./gradlew :drives:test` runs what needs no server. With servers (root, packages `samba` and `apache2`):

```sh
sudo drives/test-servers.sh start /tmp/guppy-drives
GUPPY_DRIVE_SERVERS=127.0.0.1 ./gradlew :drives:test
sudo drives/test-servers.sh stop /tmp/guppy-drives
```
