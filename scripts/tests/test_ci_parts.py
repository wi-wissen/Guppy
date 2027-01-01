# SPDX-License-Identifier: GPL-3.0-or-later
import json
import os
import pathlib
import re
import subprocess
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).resolve().parent.parent / "ci-parts.sh"
ONCE = {"try_emulator": "[1]", "emulator_leaves_out": "[]", "try_finding": "[1]", "try_school_apps": "[1]", "try_teacher": "[1]", "try_websites": "[1]", "try_pupil": "[1]", "pupil_leaves_out": "[]"}
os.environ.pop("GITHUB_STEP_SUMMARY", None)  # the tests of the script have nothing to say in the summary of a run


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
            summary = pathlib.Path(folder, ".git", "summary")
            out = subprocess.run([SCRIPT, event, draft], cwd=folder, check=True, stdout=subprocess.PIPE, text=True,
                                 env={**os.environ, "GITHUB_STEP_SUMMARY": str(summary)}).stdout
            self.summary = summary.read_text()
        found = dict(line.split("=", 1) for line in out.splitlines())
        self.draft = found.pop("draft")
        self.assertEqual({name: found.pop(name) for name in list(found) if name not in ("app", "e2e", "apis")}, ONCE)
        return found

    def tries(self, *args):
        """How often each emulator test runs, as GitHub makes the jobs from it: every combination without the excluded."""
        out = subprocess.run([SCRIPT, *args], check=True, stdout=subprocess.PIPE, text=True).stdout
        found = {name: json.loads(value) for name, value in (line.split("=", 1) for line in out.splitlines()) if "_" in name}
        times = {name: len(found[f"try_{name}"]) for name in ("finding", "school_apps", "teacher", "websites")}
        for job, names in (("emulator", ("rules", "lessons", "setups")), ("pupil", ("blocks", "pupil", "exam", "notices", "tap", "arrange", "bar", "localsend", "updates", "web_kiosk", "archives", "accounts"))):
            for name in names:
                times[name] = len([it for it in found[f"try_{job}"] if {"test": name, "try": it} not in found[f"{job}_leaves_out"]])
        return times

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
        for event in ("push", "workflow_dispatch"):
            self.assertEqual(self.parts("docs/a.md", event=event, draft=""), {"app": "true", "e2e": "true", "apis": "[30, 36]"}, event)

    def test_the_summary_says_how_much_ran(self):
        for draft, files, said in (
                ("false", ["android/app/A.kt"], "**Full: both versions, Android 11 and 16**\n"),
                ("true", ["android/app/A.kt"], "**Draft: Android 16 only**\n"),
                ("true", ["web/a.ts"], "**Website only, without the tests of the app; the installer on Android 16 only**\n"),
                ("false", ["web/a.ts"], "**Website only, without the tests of the app; the installer on both versions, Android 11 and 16**\n"),
                ("true", ["docs/a.md"], "**Documentation only: no app, no emulator**\n")):
            self.parts(*files, draft=draft)
            self.assertEqual((self.summary, self.draft), (said, draft))
        self.parts("docs/a.md", event="push", draft="")
        self.assertEqual((self.summary, self.draft), ("**Full: both versions, Android 11 and 16**\n", "false"))

    def test_the_workflow_asks_whether_it_is_a_draft_now(self):
        """The event says what was true when it happened."""
        self.assertNotIn("pull_request.draft", (SCRIPT.parent.parent / ".github/workflows/ci.yml").read_text())

    def test_the_night_repeats_every_emulator_test_and_leaves_nothing_out(self):
        night = {"rules": 5, "lessons": 5, "setups": 5, "finding": 3, "school_apps": 5, "teacher": 3, "blocks": 3, "pupil": 3, "exam": 3, "notices": 3, "tap": 3, "arrange": 3, "bar": 3, "localsend": 3, "updates": 3, "websites": 3, "web_kiosk": 3, "archives": 3, "accounts": 3}
        self.assertEqual(self.tries("schedule", ""), night)
        self.assertEqual(self.tries("workflow_dispatch", "", "true", ""), night)
        out = subprocess.run([SCRIPT, "schedule", ""], check=True, stdout=subprocess.PIPE, text=True).stdout
        self.assertTrue(out.startswith("draft=false\napp=true\ne2e=true\napis=[30, 36]\n"), out)

    def test_by_hand_only_the_named_tests_repeat(self):
        once = {"rules": 1, "lessons": 1, "setups": 1, "finding": 1, "school_apps": 1, "teacher": 1, "blocks": 1, "pupil": 1, "exam": 1, "notices": 1, "tap": 1, "arrange": 1, "bar": 1, "localsend": 1, "updates": 1, "websites": 1, "web_kiosk": 1, "archives": 1, "accounts": 1}
        self.assertEqual(self.tries("workflow_dispatch", "", "false", ""), once)
        self.assertEqual(self.tries("workflow_dispatch", "", "false", "emulator pupil blocks"), {**once, "rules": 3, "lessons": 3, "setups": 3, "pupil": 3, "blocks": 3})
        self.assertEqual(self.tries("workflow_dispatch", "", "false", "pupil, teacher", "5"), {**once, "pupil": 5, "teacher": 5})
        self.assertEqual(self.tries("workflow_dispatch", "", "false", "blocks")["pupil"], 1)
        self.assertEqual(self.tries("workflow_dispatch", "", "false", "lessons"), {**once, "lessons": 3})
        self.assertEqual(self.tries("workflow_dispatch", "", "false", "tap"), {**once, "tap": 3})
        night = self.tries("schedule", "")
        self.assertEqual(self.tries("workflow_dispatch", "", "true", "finding emulator", "4"), {**night, "finding": 4})  # never less than at night
        for times in ("2", "6", "30", "x"):
            said = subprocess.run([SCRIPT, "workflow_dispatch", "", "false", "pupil", times], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True)
            self.assertEqual((said.returncode, said.stdout), (1, ""), times)

    def test_an_unknown_name_is_refused(self):
        said = subprocess.run([SCRIPT, "workflow_dispatch", "", "false", "emulator pupill"], stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
        self.assertEqual((said.returncode, said.stdout), (1, ""))
        self.assertIn('no test "pupill"; there are: accounts archives arrange bar blocks exam finding lessons localsend notices pupil rules school_apps setups tap teacher updates web_kiosk websites', said.stderr)

    def test_the_workflow_has_no_repeated_test_the_script_does_not_know(self):
        workflow = (SCRIPT.parent.parent / ".github/workflows/ci.yml").read_text()
        self.assertEqual(re.findall(r"^        try: (.*)$", workflow, re.M),
                         [f"${{{{ fromJSON(needs.parts.outputs.try_{name}) }}}}" for name in ("emulator", "finding", "teacher", "pupil", "websites", "school_apps")])
        self.assertEqual(re.findall(r"^        test: (.*)$", workflow, re.M), ["[rules, lessons, setups]", "[brave, standard_apps]", "[teacher, two_networks]", "[blocks, pupil, exam, notices, tap, arrange, bar, localsend, updates, web_kiosk, archives, accounts]"])

    def test_every_emulator_waits_for_its_whole_system_image(self):
        for path in (SCRIPT.parent.parent / ".github/workflows").glob("*.yml"):
            steps = re.split(r"^      - ", path.read_text(), flags=re.M)
            for before, step in zip(steps, steps[1:]):
                if step.startswith("uses: reactivecircus/android-emulator-runner@"):
                    api = re.search(r"api-level: (.*)", step)[1]
                    self.assertTrue(before.startswith(f"run: scripts/load-system-image.sh {api}\n"), f"{path.name}: {before}")


if __name__ == "__main__":
    unittest.main()
