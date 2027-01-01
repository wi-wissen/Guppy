# SPDX-License-Identifier: GPL-3.0-or-later
import hashlib
import json
import pathlib
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import app_source  # noqa: E402
import release_version  # noqa: E402
import site_releases  # noqa: E402

URL = "https://example.org/guppy/"
SIGNER = "ab" * 32


class Repository(unittest.TestCase):
    """A small repository with an app."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = pathlib.Path(folder.name)
        self.git("init", "-q", "-b", "main")
        self.commit("android/app/Main.kt", "1")

    def git(self, *args):
        return subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@example.org", "-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false", *args],
                              cwd=self.folder, check=True, stdout=subprocess.PIPE, text=True).stdout.strip()

    def commit(self, name, text):
        path = self.folder / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)
        self.git("add", ".")
        self.git("commit", "-qm", name)
        return self.git("rev-parse", "HEAD")

    def source(self, revision="HEAD"):
        return app_source.source(revision, self.folder)


class VersionTest(Repository):
    def test_the_code_grows_over_both_channels(self):
        codes = []
        for number in range(3):
            self.commit("android/app/Main.kt", f"x{number}")
            codes += [release_version.testing(cwd=self.folder)[1], release_version.stable(f"0.{number}.0", cwd=self.folder)[1]]
        self.assertEqual(codes, [20, 21, 30, 31, 40, 41])

    def test_a_merge_counts_every_commit(self):
        """The count of main never falls: whatever was on it is still there."""
        before = release_version.testing(cwd=self.folder)[1]
        self.git("checkout", "-qb", "side")
        self.commit("a", "a")
        self.commit("b", "b")
        self.git("checkout", "-q", "main")
        self.git("merge", "-q", "--no-ff", "-m", "merge", "side")
        self.assertEqual(release_version.testing(cwd=self.folder)[1], before + 30)

    def test_names(self):
        self.assertRegex(release_version.testing(cwd=self.folder)[0], r"^20\d\d\.\d\d\.\d\d\.1$")
        self.assertEqual(release_version.stable("1.20.3", cwd=self.folder), ("1.20.3", 11))
        for name in ("v1.2.3", "1.2", "1.2.3-rc.1", "01.2.3", "1.2.3\n", "1.2.3;id", "", "2027.01.01.5"):
            with self.assertRaises(ValueError, msg=name):
                release_version.stable(name, cwd=self.folder)

    def test_half_a_history_is_refused(self):
        self.commit("a", "a")
        with tempfile.TemporaryDirectory() as copy:
            subprocess.run(["git", "clone", "-q", "--depth", "1", f"file://{self.folder}", copy], check=True)
            with self.assertRaises(ValueError):
                release_version.testing(cwd=copy)


class SourceTest(Repository):
    def test_only_what_is_built_in_changes_the_app(self):
        first = self.source()
        for name in ("web/a.ts", "docs/a.md", "android/app/API.md", "android/e2e/pupil.py", "android/app/src/test/java/A.kt", "scripts/a.py", "android/signer.sha256"):
            self.commit(name, "x")
            self.assertEqual(self.source(), first, name)
        for name in ("android/app/src/main/java/A.kt", "android/gradle.properties", "android/server/src/main/kotlin/A.kt", "android/app/src/main/res/raw/a.txt"):
            before = self.source()
            self.commit(name, "x")
            self.assertNotEqual(self.source(), before, name)
        self.assertIsNone(self.source("0" * 40))

    def run_of(self, sha, **more):
        return {"event": "push", "head_branch": "main", "head_sha": sha, "html_url": "here", "head_repository": {"full_name": "O/R"}, **more}

    def test_a_green_run_of_the_same_app_counts(self):
        good = self.git("rev-parse", "HEAD")
        self.commit("docs/a.md", "x")
        tested = lambda *runs: app_source.tested(self.source(), runs, "o/r", self.folder)  # noqa: E731
        self.assertEqual(tested(self.run_of("0" * 40), self.run_of(good)), "here")
        self.assertEqual(tested(self.run_of(good, event="workflow_dispatch")), "here")
        for other in ({"event": "pull_request"}, {"head_branch": "change"}, {"head_repository": {"full_name": "fork/r"}}, {"head_repository": None}):
            self.assertIsNone(tested(self.run_of(good, **other)), other)
        self.commit("android/app/Main.kt", "2")
        self.assertIsNone(tested(self.run_of(good)))


class PlanTest(Repository):
    def plan(self, stable=None, testing=None, tested=True, key=True):
        asked = []
        mode, _ = site_releases.plan(key, stable, testing, self.source(), lambda: asked.append(1) or tested, release_version.testing(cwd=self.folder), self.folder)
        return mode

    def there(self, source=None, code=None):
        name, own = release_version.testing(cwd=self.folder)
        return {"version": name, "code": code or own, "source": source or self.source()}

    def release(self, name):
        self.git("tag", f"v{name}")
        return *release_version.stable(name, cwd=self.folder), {}

    def test_without_the_key_all_is_as_before(self):
        self.assertEqual(self.plan(key=False), "preview")
        self.assertEqual(self.plan(key=False, stable=self.release("1.0.0")), "none")

    def test_the_first(self):
        self.assertEqual(self.plan(tested=False), "preview")
        self.assertEqual(self.plan(), "build")

    def test_only_a_new_and_tested_app_goes_out(self):
        old = self.there()
        self.commit("web/a.ts", "x")
        self.assertEqual(self.plan(testing=old), "keep")
        self.commit("android/app/Main.kt", "2")
        self.assertEqual(self.plan(testing=old, tested=False), "keep")
        self.assertEqual(self.plan(testing=old), "build")
        # Taken back: the same app as before, but tablets have the one in between.
        new = self.there()
        self.commit("android/app/Main.kt", "1")
        self.assertEqual(self.plan(testing=new), "build")

    def test_after_a_stable_version(self):
        old = self.there()
        stable = self.release("1.0.0")
        self.assertEqual(self.plan(stable, old), "none")
        self.commit("docs/a.md", "x")
        self.assertEqual(self.plan(stable, old), "none")
        self.commit("android/app/Main.kt", "2")
        self.assertEqual(self.plan(stable, old), "build")
        self.assertEqual(self.plan(stable, None, tested=False), "none")
        self.assertEqual(self.plan(stable, self.there()), "keep")

    def test_a_lower_code_is_never_offered(self):
        with self.assertRaises(SystemExit):
            self.plan(testing=self.there("other", 999990))


class SiteTest(Repository):
    def setUp(self):
        super().setUp()
        self.files = {}

    def release(self, name, broken=False, **more):
        self.commit("android/app/Main.kt", name)
        self.git("tag", f"v{name}")
        apk = f"apk of {name}".encode()
        self.files[(name, 1)] = apk
        self.files[(name, 2)] = f"{hashlib.sha256(b'other' if broken else apk).hexdigest()}  guppy-{name}.apk\n".encode()
        return {"tag_name": f"v{name}", "prerelease": False, "draft": False,
                "assets": [{"name": f"guppy-{name}.apk", "id": (name, 1)}, {"name": "SHA256SUMS", "id": (name, 2)}], **more}

    def build(self, *releases, testing=None, keep=None, preview=None, load=None, url=URL):
        site = self.folder / "site"
        subprocess.run(["rm", "-rf", site], check=True)
        site.mkdir()
        directory = None
        if testing:
            directory = self.folder / "signed"
            subprocess.run(["rm", "-rf", directory], check=True)
            directory.mkdir()
            (directory / f"guppy-{testing[0]}.apk").write_bytes(b"apk of testing")
        result = site_releases.build("o/r", site, url, site_releases.newest(releases, self.folder), SIGNER, directory, keep, preview,
                                     "source", testing[1] if testing else 0, lambda _, asset: self.files[asset], load)
        self.assertEqual(json.loads((site / "apk/releases.json").read_text()), result)
        self.updates = {path.stem: json.loads(path.read_text()) for path in (site / "app").glob("*.json")}
        for channel, entry in result.items():
            if channel in ("stable", "testing"):
                self.assertEqual((site / f"apk/guppy-{channel}.apk").read_bytes(), (site / "apk" / entry["file"]).read_bytes())
                self.assertEqual((site / "apk" / entry["file"]).stat().st_size, entry["size"])
        self.site = site
        return result

    def versions(self, result):
        return {channel: entry["version"] for channel, entry in result.items() if channel != "signer"}

    def test_as_long_as_nothing_is_stable_every_tablet_gets_the_testing_version(self):
        result = self.build(testing=("2027.01.01.5", 50))
        self.assertEqual(self.versions(result), {"testing": "2027.01.01.5"})
        self.assertEqual((result["signer"], result["testing"]["source"]), (SIGNER, "source"))
        self.assertEqual(self.updates["testing"], {
            "version_name": "2027.01.01.5", "version_code": 50, "url": "https://example.org/guppy/apk/guppy-2027.01.01.5.apk",
            "sha256": hashlib.sha256(b"apk of testing").hexdigest()})
        self.assertEqual(self.updates["stable"], self.updates["testing"])

    def test_both(self):
        stable = self.release("1.0.0")
        result = self.build(stable, testing=("2027.01.01.9", 90))
        self.assertEqual(self.versions(result), {"stable": "1.0.0", "testing": "2027.01.01.9"})
        self.assertEqual({name: it["version_code"] for name, it in self.updates.items()}, {"stable": 21, "testing": 90})

    def test_a_newer_stable_version_is_for_both(self):
        stable = self.release("1.0.0")
        self.assertEqual(self.versions(self.build(stable, testing=("2027.01.01.2", 20))), {"stable": "1.0.0"})
        self.assertEqual(self.updates["testing"], self.updates["stable"])
        self.assertFalse((self.site / "apk/guppy-testing.apk").exists())

    def test_the_newest_published_release(self):
        releases = [self.release("1.0.0"), self.release("1.1.0"), self.release("2.0.0", draft=True), self.release("3.0.0", prerelease=True),
                    {"tag_name": "nightly", "draft": False, "prerelease": False}, {"tag_name": "v1.2.0-rc.1", "draft": False, "prerelease": False}]
        self.assertEqual(self.versions(self.build(*releases)), {"stable": "1.1.0"})
        self.assertEqual(self.build(), {})

    def test_the_app_on_the_website_stays(self):
        """Published once, taken over by the next website."""
        first = self.build(testing=("2027.01.01.5", 50))
        online = {f"{URL}{path.relative_to(self.site)}": path.read_bytes() for path in self.site.rglob("*") if path.is_file()}
        there = site_releases.offered(URL, SIGNER, lambda address: online.get(address.partition("?")[0]), "?commit=1")
        self.assertEqual(there, first["testing"])
        self.assertEqual(self.build(keep=there, load=online.get), first)
        online[f"{URL}apk/guppy-2027.01.01.5.apk"] = b"damaged"
        with self.assertRaises(SystemExit):
            self.build(keep=there, load=online.get)

    def test_an_app_with_another_signature_is_not_there(self):
        for data in (None, json.dumps({}), json.dumps({"preview": {}, "signer": "cd" * 32}), json.dumps({"testing": {"code": 1}, "signer": "cd" * 32})):
            self.assertIsNone(site_releases.offered(URL, SIGNER, lambda _, data=data: data))

    def test_preview(self):
        preview = self.folder / "p"
        preview.mkdir()
        (preview / "guppy-0.1.0-preview.7.apk").write_bytes(b"apk")
        (preview / "signer.sha256").write_text("cd" * 32 + "\n")
        self.assertEqual(self.build(preview=preview), {"signer": "cd" * 32, "preview": {
            "version": "0.1.0-preview.7", "code": 7, "file": "guppy-0.1.0-preview.7.apk", "size": 3, "sha256": hashlib.sha256(b"apk").hexdigest()}})
        self.assertEqual(self.updates, {})

    def test_wrong_checksum(self):
        with self.assertRaises(SystemExit):
            self.build(self.release("1.0.0", broken=True))


class WorkflowTest(unittest.TestCase):
    """What nobody would notice in a green run."""
    folder = pathlib.Path(__file__).resolve().parents[2] / ".github/workflows"

    def test_the_key_is_only_where_nothing_else_runs(self):
        found = []
        for path in self.folder.glob("*.yml"):
            jobs = path.read_text().split("\njobs:\n")[1].split("\n\n  ")
            for job in jobs:
                if "GUPPY_KEYSTORE" in job:
                    found.append(path.stem)
                    self.assertRegex(job, r"\n    environment: (testing|stable)\n", path.name)
                    for word in ("gradlew", "npm", "setup-java", "GH_TOKEN", "contents: write"):
                        self.assertNotIn(word, job, path.name)
        self.assertEqual(sorted(found), ["release", "site", "site", "testing"])

    def test_nothing_starts_a_stable_release_by_itself(self):
        text = (self.folder / "release.yml").read_text()
        self.assertEqual(text.split("\non:\n")[1].split("\n\n")[0].split("\n")[0], "  workflow_dispatch:")
        self.assertNotIn("push:", text)
        for path in self.folder.glob("*.yml"):
            self.assertNotIn("workflow run release", path.read_text())


if __name__ == "__main__":
    unittest.main()
