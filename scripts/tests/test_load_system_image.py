# SPDX-License-Identifier: GPL-3.0-or-later
import os
import pathlib
import subprocess
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).resolve().parent.parent / "load-system-image.sh"


class LoadTest(unittest.TestCase):
    def load(self, *answers):
        """Runs the script against a stand-in of sdkmanager that gives [answers], one a try: whole, broken or silent."""
        with tempfile.TemporaryDirectory() as sdk:
            tool = pathlib.Path(sdk, "sdkmanager")
            tool.write_text(f"""#!/usr/bin/env bash
echo "$*" >> {sdk}/calls
folder={sdk}/system-images/android-36/google_apis/x86_64
[ ! -e "$folder/rest" ] || echo "a rest of the try before" >> {sdk}/calls
answers=({" ".join(answers)})
answer=${{answers[$(grep -c install {sdk}/calls) - 1]}}
mkdir -p "$folder"; echo x > "$folder/rest"
[ "$answer" = whole ] || [ "$answer" = silent ] || {{ echo "Warning: Error on ZipFile unknown archive" >&2; exit 1; }}
[ "$answer" = silent ] || {{ echo x > "$folder/system.img"; echo x > "$folder/package.xml"; }}
""")
            tool.chmod(0o755)
            done = subprocess.run([SCRIPT, "36"], env={**os.environ, "ANDROID_HOME": sdk, "GUPPY_SDKMANAGER": str(tool), "GUPPY_PAUSE": "0"},
                                  stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, timeout=30)
            return done.returncode, done.stdout, pathlib.Path(sdk, "calls").read_text().splitlines()

    def test_once_is_enough_if_it_arrives(self):
        status, said, calls = self.load("whole")
        self.assertEqual((status, calls), (0, ["--install system-images;android-36;google_apis;x86_64 --channel=0"]))
        self.assertNotIn("::", said)

    def test_a_broken_archive_is_thrown_away_and_loaded_again(self):
        for answers in (("broken", "whole"), ("silent", "whole"), ("broken", "silent", "whole")):
            status, said, calls = self.load(*answers)
            self.assertEqual((status, len(calls)), (0, len(answers)), calls)  # no line about a rest
            self.assertIn("::warning::", said)

    def test_it_says_clearly_that_it_does_not_work(self):
        status, said, calls = self.load("broken", "silent", "broken", "whole")
        self.assertEqual((status, len(calls)), (1, 3))
        self.assertIn("::error::Android's system image could not be loaded", said)


if __name__ == "__main__":
    unittest.main()
