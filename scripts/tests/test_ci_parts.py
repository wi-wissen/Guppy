# SPDX-License-Identifier: GPL-3.0-or-later
import pathlib
import re
import subprocess
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).resolve().parent.parent / "ci-parts.sh"


class PartsTest(unittest.TestCase):
    def parts(self, *files, event="pull_request", draft="false", moved=None):
        """What the script says about a pull request that changes [files], in the merge commit GitHub makes."""
        with tempfile.TemporaryDirectory() as folder:
            def git(*args):
                subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@example.org", "-c", "commit.gpgsign=false", *args],
                               cwd=folder, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            def write(name):
                path = pathlib.Path(folder, name)
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(name * 20)
                git("add", ".")
            git("init", "-q", "-b", "main")
            write("android/app/Old.kt")
            git("commit", "-qm", "start")
            git("checkout", "-qb", "change")
            for name in files:
                write(name)
            if moved:
                pathlib.Path(folder, moved).parent.mkdir(parents=True, exist_ok=True)
                git("mv", "android/app/Old.kt", moved)
            git("commit", "-qm", "change", "--allow-empty")
            git("checkout", "-q", "main")
            write("android/server/Other.kt")       # somebody else's, not part of this pull request
            git("commit", "-qm", "main goes on")
            git("merge", "-q", "--no-ff", "-m", "merge", "change")
            out = subprocess.run([SCRIPT, event, draft], cwd=folder, check=True, stdout=subprocess.PIPE, text=True).stdout
        return dict(line.split("=", 1) for line in out.splitlines())

    def test_documentation_needs_neither_app_nor_website(self):
        for files in (["docs/SPEC.md", "docs/screenshots/app/start.webp"], ["README.md", "CLAUDE.md", "branding/logo.svg"], ["android/app/API.md"]):
            self.assertEqual(self.parts(*files), {"app": "false", "e2e": "false", "apis": "[30, 36]"}, files)

    def test_the_website_needs_the_app_only_to_install_it(self):
        self.assertEqual(self.parts("web/src/main.ts", "docs/SPEC.md"), {"app": "true", "e2e": "false", "apis": "[30, 36]"})

    def test_everything_else_runs_all(self):
        for files in (["android/app/A.kt"], ["shared/config-fixtures/a.json"], [".github/workflows/ci.yml"], ["web/a.ts", "scripts/a.sh"],
                      ["something/new.txt"], ["docs/a.md", "android/app/src/main/res/raw/a.txt"], ["Makefile"], []):
            self.assertEqual(self.parts(*files), {"app": "true", "e2e": "true", "apis": "[30, 36]"}, files)
        # Taken out of the app: a rename must not look like a new document.
        self.assertEqual(self.parts(moved="docs/Old.md")["e2e"], "true")

    def test_the_app_is_built_from_nothing_in_web_or_docs(self):
        """What both parts use lies in shared/. Otherwise a change there would have to run everything."""
        root = SCRIPT.parent.parent
        names = subprocess.run(["git", "ls-files", "android", "shared"], cwd=root, check=True, stdout=subprocess.PIPE, text=True).stdout.splitlines()
        found = []
        for name in names:
            if name.endswith((".kt", ".kts", ".py", ".sh", ".json", ".toml", ".properties", ".xml")):
                text = (root / name).read_text(errors="replace")
                found += [f"{name}: {it[0]}" for it in re.finditer(r"""\.\./(web|docs|branding)\b.*|["'](web|docs|branding)/[^"']*["'].*""", text)]
        self.assertEqual(found, [])

    def test_a_draft_runs_on_one_android(self):
        self.assertEqual(self.parts("android/app/A.kt", draft="true"), {"app": "true", "e2e": "true", "apis": "[36]"})

    def test_other_events_leave_nothing_out(self):
        for event in ("push", "schedule", "workflow_dispatch"):
            self.assertEqual(self.parts("docs/a.md", event=event, draft=""), {"app": "true", "e2e": "true", "apis": "[30, 36]"}, event)


if __name__ == "__main__":
    unittest.main()
