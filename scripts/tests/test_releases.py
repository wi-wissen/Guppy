# SPDX-License-Identifier: GPL-3.0-or-later
import hashlib
import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import release_version  # noqa: E402
import site_releases  # noqa: E402


class VersionTest(unittest.TestCase):
    def test_examples(self):
        self.assertEqual(release_version.parse("v1.2.3"), ("1.2.3", 1020399, "stable"))
        self.assertEqual(release_version.parse("v1.2.3-rc.4"), ("1.2.3-rc.4", 1020304, "testing"))

    def test_codes_sort_like_versions(self):
        tags = ["v0.1.0-rc.1", "v0.1.0-rc.98", "v0.1.0", "v0.1.1-rc.1", "v0.1.99", "v0.2.0-rc.1", "v0.99.99", "v1.0.0-rc.1", "v1.0.0"]
        codes = [release_version.parse(tag)[1] for tag in tags]
        self.assertEqual(codes, sorted(set(codes)))

    def test_refused(self):
        for tag in ("1.2.3", "v1.2", "v1.2.3-beta", "v01.2.3", "v1.100.0", "v1.2.3-rc.0", "v1.2.3-rc.99", "v1.2.3\n", "v9999.0.0", "v1.2.3;id"):
            with self.assertRaises(ValueError, msg=tag):
                release_version.parse(tag)


class SiteTest(unittest.TestCase):
    def release(self, tag, prerelease=False, draft=False, broken=False):
        apk = f"apk of {tag}".encode()
        name = f"guppy-{tag[1:]}.apk"
        sums = f"{hashlib.sha256(b'other' if broken else apk).hexdigest()}  {name}\n".encode()
        self.files = getattr(self, "files", {})
        self.files.update({(tag, 1): apk, (tag, 2): sums})
        return {"tag_name": tag, "prerelease": prerelease, "draft": draft,
                "assets": [{"name": name, "id": (tag, 1)}, {"name": "SHA256SUMS", "id": (tag, 2)}]}

    def build(self, *releases):
        with tempfile.TemporaryDirectory() as directory:
            site = pathlib.Path(directory)
            signer = site / "signer.sha256"
            signer.write_text("ab" * 32 + "\n")
            result = site_releases.build("o/r", site, releases, "https://example.org/guppy/", lambda _, asset: self.files[asset], signer)
            self.assertEqual(json.loads((site / "apk/releases.json").read_text()), result)
            self.assertEqual(result.pop("signer", None), "ab" * 32 if releases and result else None)
            self.updates = {path.stem: json.loads(path.read_text()) for path in (site / "app").glob("*.json")}
            for channel, entry in result.items():
                self.assertEqual((site / f"apk/guppy-{channel}.apk").read_bytes(), (site / "apk" / entry["file"]).read_bytes())
                self.assertEqual((site / "apk" / entry["file"]).stat().st_size, entry["size"])
            return {channel: entry["version"] for channel, entry in result.items()}

    def test_newest_of_each_channel(self):
        self.assertEqual(self.build(
            self.release("v1.0.0"), self.release("v1.1.0"), self.release("v1.2.0-rc.1", True),
            self.release("v1.2.0-rc.2", True), self.release("v2.0.0", draft=True), self.release("v3.0.0", True),
            self.release("nightly"),
        ), {"stable": "1.1.0", "testing": "1.2.0-rc.2"})

    def test_old_candidate_is_left_out(self):
        self.assertEqual(self.build(self.release("v1.0.0-rc.3", True), self.release("v1.0.0")), {"stable": "1.0.0"})

    def test_updates_of_the_app(self):
        self.build(self.release("v1.1.0"), self.release("v1.2.0-rc.2", True))
        self.assertEqual({name: update["version_code"] for name, update in self.updates.items()},
                         {"stable": 1010099, "testing": 1020002})
        self.assertEqual(self.updates["stable"], {
            "version_name": "1.1.0", "version_code": 1010099, "url": "https://example.org/guppy/apk/guppy-1.1.0.apk",
            "sha256": hashlib.sha256(b"apk of v1.1.0").hexdigest()})
        # The candidate has become the stable version: tablets on "testing" get that.
        self.build(self.release("v1.2.0-rc.2", True), self.release("v1.2.0"))
        self.assertEqual(self.updates["testing"], self.updates["stable"])
        self.build(self.release("v1.0.0-rc.1", True))
        self.assertEqual(list(self.updates), ["testing"])

    def test_nothing_released(self):
        self.assertEqual(self.build(), {})
        self.assertEqual(self.updates, {})

    def test_wrong_checksum(self):
        with self.assertRaises(SystemExit):
            self.build(self.release("v1.0.0", broken=True))


if __name__ == "__main__":
    unittest.main()
