"""The check that no release contains the hooks of the emulator tests."""
import pathlib
import subprocess
import tempfile
import unittest
import zipfile

SCRIPT = pathlib.Path(__file__).parents[1] / "check-test-hooks.py"
HOOKS = b"keep_usb usb_evidence GuppyE2e"


class CheckTestHooks(unittest.TestCase):
    def check(self, how, manifest, code):
        with tempfile.TemporaryDirectory() as folder:
            apk = pathlib.Path(folder) / "app.apk"
            with zipfile.ZipFile(apk, "w") as app:
                app.writestr("AndroidManifest.xml", manifest)
                if code is not None:
                    app.writestr("classes.dex", b"")
                    app.writestr("classes2.dex", code)
            return subprocess.run([SCRIPT, how, apk], capture_output=True, text=True)

    def test_release(self):
        self.assertEqual(self.check("without", b"HomeActivity", b"Guppy").returncode, 0)

    def test_release_with_a_hook(self):
        for manifest, code in ((b"", b"usb_evidence"), (b".E2eReceiver", b"x"), (".E2eReceiver".encode("utf-16-le"), b"x")):
            result = self.check("without", manifest, code)
            self.assertEqual(result.returncode, 1, (manifest, code))
            self.assertIn("contains", result.stderr)

    def test_nothing_to_look_at_is_no_success(self):
        self.assertNotEqual(self.check("without", b"", None).returncode, 0)

    def test_app_for_the_emulators(self):
        self.assertEqual(self.check("with", b".E2eReceiver", HOOKS).returncode, 0)
        result = self.check("with", b".E2eReceiver", b"keep_usb GuppyE2e")
        self.assertIn("lacks usb_evidence", result.stderr)
        self.assertEqual(result.returncode, 1)


if __name__ == "__main__":
    unittest.main()
