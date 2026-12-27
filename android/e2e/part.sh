#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# One part of the emulator tests on a fresh emulator, see the job "emulator" in ci.yml. Same variables as run.sh.
#
#   part.sh rules|lessons     the two parts of run.sh
#   part.sh setups            installing apps, the setup with a QR code, the school server
set -uo pipefail
export PYTHONUNBUFFERED=1 # every line at once, so the log tells how long each check took
here=$(dirname "$0")
case "${1:-}" in
    rules | lessons) GUPPY_PART=$1 exec "$here/run.sh" ;;
    setups)
        # Each also runs if the one before fails; school.py needs the tablet of qr.sh.
        failed=0
        "$here/apps.py" || failed=1
        "$here/qr.sh" || failed=1
        "$here/school.py" || failed=1
        exit $failed ;;
    *) echo "usage: $0 rules|lessons|setups" >&2; exit 2 ;;
esac
