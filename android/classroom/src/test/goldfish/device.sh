#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Test only: a pupil device of Goldfish OS out of a checkout of goldfish-os, without its image: the real
# goldfish-classroom-prepare, goldfish-classroomd and goldfish-classroom-session behind OpenSSH's sshd with the real
# sshd_config, announced by Avahi. There is no desktop, so there are no pictures, and no firewall. With GUPPY_SCREEN=1
# screen.py stands in for the desktop. Its host name r900-07 is its own (UTS namespace). For a throw-away machine: it
# installs files in /usr/lib, /etc and /run.
#
#   sudo device.sh GOLDFISH_OS SCHOOL_KEY [LOG-FOLDER]    runs until it is ended
#
# Needs dbus, avahi-daemon, openssh-server and python3-gi of the distribution, python3-pil for screen.py (GUPPY_PYTHON,
# default python3).
set -euo pipefail
if [ "${1:-}" != inside ]; then
    exec unshare --uts bash "$0" inside "$@"
fi
src=$2 key=$3 out=${4:-/tmp}
python=${GUPPY_PYTHON:-python3} daemon=
# What it does goes to its output: a hang on a build server is seen there.
set -x
hostname r900-07

install -d /usr/lib/goldfish /usr/libexec/goldfish-classroom /etc/goldfish/config /run/sshd /run/dbus
install -m 0644 "$src"/classroom/goldfish_classroom*.py "$src/classroom/goldfish_rfb.py" "$src"/system/usr/lib/goldfish/*.py /usr/lib/goldfish/
install -m 0755 "$src"/classroom/goldfish-classroom{d,-prepare,-session,-capture,-viewer} /usr/libexec/goldfish-classroom/
# Never switch this machine off.
sed -i 's|^SYSTEMCTL = .*|SYSTEMCTL = "/bin/true"|' /usr/lib/goldfish/goldfish_classroom_controls.py
install -m 0644 "$src/classroom/system/io.github.wi_wissen.GoldfishOS.Classroom.conf" /usr/share/dbus-1/system.d/
# Older versions of OpenSSH have no PAMServiceName.
sed '/^PAMServiceName/d; s/^UsePAM yes/UsePAM no/' "$src/classroom/system/sshd_config" > /run/goldfish-test-sshd_config
# Without a home: /etc/skel of a build server is huge, and copying it took longer than the test waits.
id schule > /dev/null 2>&1 || useradd -M schule
id goldfish-classroom > /dev/null 2>&1 || useradd -r -s /bin/sh -d / goldfish-classroom
if [ -n "${GUPPY_SCREEN:-}" ]; then
    for part in capture viewer; do
        sed "1s|.*|#!$(command -v "$python") -I|" "$(dirname "$0")/screen.py" > "/usr/libexec/goldfish-classroom/goldfish-classroom-$part"
    done
    # goldfish-classroomd starts them as soon as there is a session bus; nobody talks to it.
    session=/run/user/$(id -u schule)
    install -d -o schule "$session" /run/goldfish-test
    rm -f /run/goldfish-test/*
    touch "$session/bus"
fi
# Without PAM, sshd takes a locked account for closed.
usermod -p '*' goldfish-classroom
"$python" -c 'import json, sys; print(json.dumps({"version": 1, "private_key": open(sys.argv[1]).read()}))' "$key" \
    > /etc/goldfish/config/classroom.json
chmod 0600 /etc/goldfish/config/classroom.json
echo '{"version": 1, "room": "r900", "number": "07"}' > /etc/goldfish/config/device.json
[ -e /etc/ssh/ssh_host_ed25519_key ] || ssh-keygen -q -t ed25519 -N "" -f /etc/ssh/ssh_host_ed25519_key
[ -S /run/dbus/system_bus_socket ] || dbus-daemon --system --fork
dbus-send --system --type=method_call --dest=org.freedesktop.DBus / org.freedesktop.DBus.ReloadConfig || true
avahi-daemon --check 2> /dev/null || avahi-daemon -D --no-rlimits
"$python" /usr/libexec/goldfish-classroom/goldfish-classroom-prepare
# sshd would keep its log for root.
install -m 0644 /dev/null "$out/goldfish-sshd.log"
/usr/sbin/sshd -D -f /run/goldfish-test-sshd_config -o Port=47100 -E "$out/goldfish-sshd.log" &
sshd=$!
trap 'kill "$sshd" ${daemon:+"$daemon"} 2> /dev/null; rm -rf /etc/goldfish/config/classroom.json /run/goldfish-classroom' EXIT
export GOLDFISH_CLASSROOM_TEST_BOOT=${GOLDFISH_CLASSROOM_TEST_BOOT:-boot1}
"$python" /usr/libexec/goldfish-classroom/goldfish-classroomd > "$out/goldfish-classroomd.log" 2>&1 &
daemon=$!
echo "ready"
wait $daemon
