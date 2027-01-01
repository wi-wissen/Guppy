# SPDX-License-Identifier: GPL-3.0-or-later
import importlib.util
import json
import pathlib
import tempfile
import unittest
from unittest import mock

HERE = pathlib.Path(__file__).resolve().parent.parent
spec = importlib.util.spec_from_file_location("android_support", HERE / "android_support.py")
support = importlib.util.module_from_spec(spec)
spec.loader.exec_module(support)


def page(**changes):
    ends = {"37": "false", "36": "false", "35": "false", "34": "false", "33": "2026-02-02", "32": "2025-03-03", "31": "2025-03-03", "30": "2024-02-05", "29": "2023-03-06", "14-15": "true", **changes}
    return "---\ntitle: Android OS\nreleases:\n" + "".join(
        f'  - releaseCycle: "x{api}"\n    apiVersion: "{api}"\n    releaseDate: 2020-01-01\n    eol: {end}\n\n' for api, end in ends.items())


class SupportTest(unittest.TestCase):
    def test_only_versions_that_have_ended(self):
        self.assertEqual(support.read(page()), {30: "2024-02-05", 31: "2025-03-03", 32: "2025-03-03", 33: "2026-02-02"})
        self.assertEqual(support.read(page(**{"34": "2027-03-01"}))[34], "2027-03-01")

    def test_a_page_that_looks_different(self):
        for text in ("", "<html>", page(**{"34": "true"}), page().replace("apiVersion", "api")):
            with self.assertRaises(ValueError):
                support.read(text)

    def test_without_the_source_the_website_gets_the_list_of_the_repository(self):
        with tempfile.TemporaryDirectory() as folder, mock.patch.object(support.urllib.request, "urlopen", side_effect=OSError("away")), mock.patch("builtins.print"):
            out = pathlib.Path(folder) / "app/android-support.json"
            support.main(str(out))
            self.assertEqual(out.read_text(), support.BUILT_IN.read_text())
        self.assertEqual(json.loads(support.BUILT_IN.read_text())["ends"]["33"], "2026-02-02")


if __name__ == "__main__":
    unittest.main()
