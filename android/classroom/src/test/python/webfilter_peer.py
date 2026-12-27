# SPDX-License-Identifier: GPL-3.0-or-later
"""Test only: what goldfish_classroom_webfilter.py makes of a JSON list of texts on stdin."""

import json
import sys

sys.path.insert(0, sys.argv[1])
import goldfish_classroom_webfilter as webfilter  # noqa: E402

texts = json.load(sys.stdin)
sites = [webfilter.site(text) for text in texts]
print(json.dumps([[site, site and webfilter.shown(site)] for site in sites]))
