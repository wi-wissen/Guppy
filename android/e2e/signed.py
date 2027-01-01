#!/usr/bin/env python3
"""A trial, not for main: release builds signed our way, one over the other."""
import os
import re
from tablet import APP, adb, check, end, shell, until
D = os.environ["APKS"]
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
code = lambda: int(re.search(r"versionCode=(\d+)", shell(f"dumpsys package {APP}") or "") [1])
put = lambda name, *more: adb("install", "-r", *more, f"{D}/{name}.apk").strip()
said = put("testing"); check("the testing version installs", "Success" in said, said)
first = code(); print("note ", first, shell(f"dumpsys package {APP} | grep -m1 versionName").strip())
said = shell(f"dpm set-device-owner {APP}/.admin.AdminReceiver"); check("as device owner", "Success" in said, said)
said = put("foreign"); check("one with another key is refused", "UPDATE_INCOMPATIBLE" in said, said)
said = put("stable"); check("the stable version replaces it", "Success" in said and code() == first + 1, said)
print("note ", code(), shell(f"dumpsys package {APP} | grep -m1 versionName").strip())
check("it is the device owner still", APP in shell("dumpsys device_policy | grep -A3 'Device Owner'"))
said = put("testing"); check("the older testing version is refused", "DOWNGRADE" in said and code() == first + 1, said)
said = put("next"); check("the next testing version replaces the stable one", "Success" in said and code() > first + 1, said)
end()
