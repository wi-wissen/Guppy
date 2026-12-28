#!/usr/bin/env python3
"""A trial, not for main: how long a page of the settings stands after a restart."""
import pathlib
source = pathlib.Path(__file__).with_name("pupil.py").read_text()
exec(compile(source[:source.index('say("What a pupil leaves")')], "pupil-head", "exec"))
API = int(shell("getprop ro.build.version.sdk"))
part = source[source.index("def in_settings"):source.index("if API >= 35:\n    say(\"Android's settings without")]
exec(compile(part, "pupil-part", "exec"))
print("STATE", state(), flush=True)
shell(f"pm revoke {APP} android.permission.WRITE_SECURE_SETTINGS")
shell("settings delete secure enabled_accessibility_services; settings put secure accessibility_enabled 0")
time.sleep(5)


page = lambda: shell("am start -a android.settings.SETTINGS")
led_away("before", page, 5)
for back in (10, 60, 60):
    print("CLOCK", back, shell(f"settings put global auto_time 0; date; date @$(( $(date +%s) - {back} )); date"), flush=True)
    led_away(f"with the clock set back by {back} s", page, 5)
    shell(f"date @$(( $(date +%s) + {back} ))")
    led_away("with the clock set forward", page, 3)
# Does the measuring see a standstill?
import threading
def stop_the_world():
    time.sleep(0.35)
    for command in ("stop", "start"):
        print("AVD", command, adb("emu", "avd", command).strip(), flush=True)
        time.sleep(5 if command == "stop" else 0)
for _ in range(4):
    threading.Thread(target=stop_the_world).start()
    led_away("with a standstill", page, 1)
    time.sleep(4)
end()
