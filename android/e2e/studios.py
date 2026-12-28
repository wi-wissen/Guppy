#!/usr/bin/env python3
"""A trial, not for main: how long a page of the settings stands after a restart."""
import pathlib
source = pathlib.Path(__file__).with_name("pupil.py").read_text()
exec(compile(source[:source.index('say("What a pupil leaves")')], "pupil-head", "exec"))
exec(compile(source[source.index("def helped"):source.index('say("Wi-Fi and Bluetooth")')].split('\nteacher.close')[0], "pupil-watch", "exec")) if False else None
API = int(shell("getprop ro.build.version.sdk"))
part = source[source.index("def in_settings"):source.index("def led_away")]
exec(compile(part, "pupil-part", "exec"))
print("STATE", state(), flush=True)
shell(f"pm revoke {APP} android.permission.WRITE_SECURE_SETTINGS")
shell("settings delete secure enabled_accessibility_services; settings put secure accessibility_enabled 0")
time.sleep(5)


def measured(name, times):
    for at in range(times):
        shell("logcat -b events -c; logcat -c; rm -f /data/local/tmp/beat")
        shell("(for i in $(seq 200); do date +%s%3N; sleep 0.05; done > /data/local/tmp/beat 2>/dev/null) >/dev/null 2>&1 &")
        begun = time.monotonic()
        load = shell("cat /proc/loadavg").strip()
        shell("am start -a android.settings.SETTINGS")
        took = time.monotonic() - begun
        time.sleep(2)
        asked = time.monotonic()
        now = in_settings()
        asked = time.monotonic() - asked
        gone = until(lambda: not in_settings(), 40)
        total = time.monotonic() - begun
        time.sleep(1)
        beat = [int(it) for it in shell("cat /data/local/tmp/beat").split() if it.isdigit()]
        gaps = [(a, b - a) for a, b in zip(beat, beat[1:]) if b - a > 300]
        print(f"LED {name} {at}: after 2 s {'STAYED' if now else 'gone'}, start {took:.1f} s, question {asked:.1f} s, gone {gone} after {total:.1f} s, load {load}, gaps {gaps}", flush=True)
        if now or at == 0:
            print(shell("logcat -d -b events -v epoch | grep -E 'wm_' | grep -iE 'settings|goldfish|DefaultApp' | cut -c1-200 | head -60"), flush=True)
            print(shell("logcat -d -v epoch | grep -iE ' Guppy|ActivityTaskManager: (START|Displayed)|ANR|Choreographer|Slow|lowmemory|am_' | cut -c1-240 | head -60"), flush=True)
        shell("input keyevent HOME; pkill -f 'seq 200'")
        time.sleep(.5)


measured("before", 5)
for turn in range(7):
    boot = boot_count()
    adb("reboot")
    until(lambda: "device" not in adb("devices").split("\n", 1)[-1], 60)
    adb("wait-for-device")
    until(lambda: boot_count() == boot + 1, 240)
    reconnect(boot + 1)
    check("after a reset", until(reset_done, 240), state())
    if turn % 2:
        teacher = connect()
        check("the teacher is there", teacher.state)
    print("CLOCK", time.time(), shell("date +%s.%3N; uptime").split("\n"), flush=True)
    measured(f"restart {turn}", 6)
    if turn % 2:
        teacher.close()
end()
