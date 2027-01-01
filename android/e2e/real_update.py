#!/usr/bin/env python3
"""A trial, not for main: the first signed version updates itself from guppy.wi7.net. The release has no hook, so only the log is seen."""
import json, os, pathlib, re, time
from tablet import APP, adb, check, end, give_up, root, shell, until
OLD, NEW, LOG = os.environ["OLD"], int(os.environ["NEW"]), pathlib.Path(os.environ["LOG"])
adb("wait-for-device"); until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180); root()
said = adb("install", OLD); check("the first signed version installs", "Success" in said, said)
code = lambda: int(re.search(r"versionCode=(\d+)", shell(f"dumpsys package {APP}"))[1])
check("it is the old one", code() == 17190, code())
said = []
check("device owner", until(lambda: said.append(shell(f"dpm set-device-owner {APP}/.admin.AdminReceiver")) or "Success" in said[-1], 120), said[-1:])
shell(f"cmd appops set {APP} PROJECT_MEDIA allow; cmd appops set {APP} MANAGE_EXTERNAL_STORAGE allow; pm grant {APP} android.permission.WRITE_SECURE_SETTINGS; cmd notification allow_listener {APP}/.notices.NoticeListener")
for name, content in {"device.json": {"room": "upd", "number": "01"}, "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"},
                      "network.json": {"wifi": {"ssid": "AndroidWifi", "password": ""}}, "android.json": {"apps": []}}.items():
    adb("shell", f"content write --uri content://{APP}.setup/{name}", data=json.dumps({"version": 1, **content}).encode())
# Goes on without adb, which the finish closes.
shell(f"setsid sh -c 'for g in /sys/fs/cgroup /acct /dev/cpuctl; do echo $$ > $g/cgroup.procs; done; for i in $(seq 110); do log -t E2EUPD \"$(dumpsys package {APP} | grep -m1 versionCode) owner=$(dumpsys device_policy | grep -c {APP}/.admin.AdminReceiver) pid=$(pidof {APP}) top=$(dumpsys activity activities | grep -m1 ResumedActivity)\"; sleep 5; done' </dev/null >/dev/null 2>&1 &")
answer = shell(f"am broadcast -n {APP}/.setup.FinishReceiver"); check("the setup is accepted", "result=1" in answer, answer)
text = lambda: LOG.read_text(errors="replace")
seen = lambda: [line for line in text().splitlines() if "E2EUPD" in line]
came = until(lambda: any(f"versionCode={NEW} " in line for line in seen()), 420)
time.sleep(40)
check("the new version is installed by itself", came, seen()[-3:])
last = seen()[-1] if seen() else ""
check("it is device owner still, runs, and the start screen is in front", "owner=0" not in last and re.search(r"pid=\d", last) and "HomeActivity" in last, last)
for line in seen()[:: max(1, len(seen()) // 8)]: print("note ", line[:330])
for line in [it for it in text().splitlines() if re.search(r"Guppy  ?:|PackageManager.*goldfish|MY_PACKAGE_REPLACED|FATAL", it)][-40:]: print("log  ", line[:230])
end()
