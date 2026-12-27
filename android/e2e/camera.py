#!/usr/bin/env python3
"""Trial: does the camera app open and take a picture, before and after the setup of Guppy?"""
import re
import sys
import time

from tablet import nodes, shell

when = " ".join(sys.argv[1:])
print("note ", when, "| cameras:", re.findall(r"Number of camera devices: \d+|Device \d+ maps to \S+|Facing: \w+", shell("dumpsys media.camera"))[:8])


def pictures():
    return shell("find /data/media/0/DCIM /sdcard/DCIM -type f 2>/dev/null | sort -u").split()


def look(name, command):
    shell("input keyevent HOME; logcat -c")
    before = pictures()
    shell(command)
    for at in (2, 6):
        time.sleep(at)
        line = shell("dumpsys activity activities | grep -m1 ResumedActivity").strip()[:140]
        print(f"note  {when} | {name}, {at}: {line}")
    for _ in range(4):  # questions of the first start
        button = next((n for n in nodes() if n.words & {"While using the app", "WHILE USING THE APP", "NEXT", "Next", "OK", "Allow"}), None)
        if not button:
            break
        shell(f"input tap {button.x} {button.y}")
        time.sleep(3)
    print(f"note  {when} | {name}, says:", sorted(set().union(*(n.words for n in nodes()), set()))[:20])
    shutter = next((n for n in nodes() if "Shutter" in n.words), None)
    if shutter:
        shell(f"input tap {shutter.x} {shutter.y}")
    time.sleep(5)
    print(f"note  {when} | {name}, new pictures:", [p for p in pictures() if p not in before])
    print(shell("logcat -d -v time | grep -E 'START u0|led away|AndroidRuntime|CAM_|CameraService|camera2|Finishing' | tail -40"))


look("icon", "monkey -p com.android.camera2 -c android.intent.category.LAUNCHER 1 >/dev/null")
look("still image", "am start -a android.media.action.STILL_IMAGE_CAMERA")
print("note  no-one is left", flush=True)
