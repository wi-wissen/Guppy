# SPDX-License-Identifier: GPL-3.0-or-later
import base64
import hashlib
import importlib.util
import io
import pathlib
import subprocess
import tempfile
import unittest
import zipfile

HERE = pathlib.Path(__file__).resolve().parent.parent
spec = importlib.util.spec_from_file_location("fdroid_apps", HERE / "fdroid_apps.py")
fdroid = importlib.util.module_from_spec(spec)
spec.loader.exec_module(fdroid)
SIGNER = "ab" * 32


def version(code=1, *, signer=SIGNER, sdk=21, **more):
    manifest = {"versionCode": code, "signer": {"sha256": [signer]}, "usesSdk": {"minSdkVersion": sdk}}
    if "nativecode" in more:
        manifest["nativecode"] = more.pop("nativecode")
    return {"manifest": manifest, **more}


def entry(*versions, **about):
    return {"metadata": {"name": {"en-US": "Example"}, "preferredSigner": SIGNER, **about}, "versions": {str(at): it for at, it in enumerate(versions)}}


class ListTest(unittest.TestCase):
    def test_a_line(self):
        data = entry(version(), name={"en-US": "Chess", "de": "Schach"}, summary={"en-US": "Play\nchess  now", "de-DE": "x" * 300, "fr": "Jouer"})
        line = fdroid.app("org.example.chess", data)
        self.assertEqual(line[:5], ["org.example.chess", SIGNER, "Chess", "Schach", "Play chess now"])
        self.assertEqual((len(line[5]), line[5][-1], line[6]), (fdroid.TEXT, "…", ""))

    def test_only_what_tablets_can_use(self):
        self.assertIsNone(fdroid.app("org.example.app", entry(version(nativecode=["x86_64"]))))
        self.assertIsNone(fdroid.app("org.example.app", entry(version(signer="cd" * 32))))
        self.assertIsNone(fdroid.app("org.example.app", entry(version(releaseChannels=["Beta"]))))
        self.assertIsNone(fdroid.app("../app", entry(version())))
        self.assertIsNotNone(fdroid.app("org.example.app", entry(version(2, nativecode=["x86_64"]), version(1, nativecode=["arm64-v8a"]))))

    def test_notes(self):
        self.assertEqual(fdroid.app("org.example.app", entry(version(2, antiFeatures={"Ads": {}, "NonFreeNet": {}, "NoSourceSince": {}}), version(1)))[6], "an")
        self.assertEqual(fdroid.app("org.example.app", entry(version(sdk=33)))[6], "o")
        self.assertEqual(fdroid.app("org.example.app", entry(version(2, sdk=33), version(1, sdk=26)))[6], "")

    def test_order(self):
        index = {"repo": {"timestamp": 5000}, "packages": {"org.b.c": entry(version(), name={"en-US": "beta"}), "org.a.b": entry(version(), name={"en-US": "Zeta"})}}
        made = fdroid.make(index)
        self.assertEqual((made["version"], made["time"], [it[0] for it in made["apps"]]), (1, 5, ["org.b.c", "org.a.b"]))


class SignatureTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = pathlib.Path(folder.name)
        for name in ("own", "other"):
            self.run_("req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", self.folder / f"{name}.key", "-out", self.folder / f"{name}.pem", "-subj", f"/CN={name}", "-days", "2")

    def run_(self, *args):
        subprocess.run(["openssl", *map(str, args)], check=True, stderr=subprocess.DEVNULL)

    def jar(self, by="own", content=b'{"index": 1}', inside=None, also=()):
        def line(data):
            return base64.b64encode(hashlib.sha256(data).digest()).decode()
        manifest = f"Manifest-Version: 1.0\r\n\r\nName: entry.json\r\nSHA-256-Digest: {line(content)}\r\n\r\n".encode()
        signed = f"Signature-Version: 1.0\r\nSHA-256-Digest-Manifest: {line(manifest)}\r\n\r\n".encode()
        (self.folder / "signed").write_bytes(signed)
        more = [it for name in also for it in ("-certfile", self.folder / f"{name}.pem")]
        self.run_("cms", "-sign", "-binary", "-in", self.folder / "signed", "-signer", self.folder / f"{by}.pem", "-inkey", self.folder / f"{by}.key", *more, "-outform", "DER", "-out", self.folder / "block")
        out = io.BytesIO()
        with zipfile.ZipFile(out, "w") as archive:
            for name, data in (("entry.json", inside or content), ("META-INF/MANIFEST.MF", manifest), ("META-INF/A.SF", signed), ("META-INF/A.RSA", (self.folder / "block").read_bytes())):
                archive.writestr(name, data)
        return out.getvalue()

    def test_signature(self):
        own = self.folder / "own.pem"
        self.assertEqual(fdroid.signed_entry(self.jar(), own), {"index": 1})
        with self.assertRaises(ValueError):
            fdroid.signed_entry(self.jar(inside=b'{"index": 2}'), own)
        for wrong in (self.jar("other"), self.jar("other", also=["own"])):       # its own certificate beside the right one
            with self.assertRaises(subprocess.CalledProcessError):
                fdroid.signed_entry(wrong, own)

    def test_certificate_of_fdroid(self):
        pem = "".join(fdroid.CERTIFICATE.read_text().splitlines()[1:-1])
        self.assertIn(hashlib.sha256(base64.b64decode(pem)).hexdigest(), fdroid.__doc__)


if __name__ == "__main__":
    unittest.main()
