#!/usr/bin/env python3
"""Looks for ways from a pupil tablet into real settings. Judges nothing: prints what stays open, for a person to read.

    doors.py <package of an installed app>
"""
import re
import sys
import time

from tablet import APP, end, find, hook, nodes, on_top, reset_done, say, shell, shot, until

victim = sys.argv[1]
S = "android.settings."
OF_APP = f"-d package:{victim}"
KNOWN = [
    # Special rights an app sends to
    (S + "MANAGE_ALL_FILES_ACCESS_PERMISSION", ""), (S + "MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", OF_APP),
    (S + "action.MANAGE_OVERLAY_PERMISSION", OF_APP), (S + "MANAGE_UNKNOWN_APP_SOURCES", OF_APP),
    (S + "USAGE_ACCESS_SETTINGS", ""), (S + "action.MANAGE_WRITE_SETTINGS", OF_APP),
    (S + "ACTION_NOTIFICATION_LISTENER_SETTINGS", ""), (S + "NOTIFICATION_POLICY_ACCESS_SETTINGS", ""),
    (S + "REQUEST_SCHEDULE_EXACT_ALARM", OF_APP), (S + "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", OF_APP),
    (S + "PICTURE_IN_PICTURE_SETTINGS", OF_APP), (S + "MANAGE_APP_USE_FULL_SCREEN_INTENT", OF_APP), (S + "REQUEST_MANAGE_MEDIA", OF_APP),
    (S + "REQUEST_SET_AUTOFILL_SERVICE", OF_APP),
    # The app itself
    (S + "APPLICATION_DETAILS_SETTINGS", OF_APP), (S + "APP_NOTIFICATION_SETTINGS", f"--es {'android.provider.extra.APP_PACKAGE'} {victim}"),
    (S + "APP_OPEN_BY_DEFAULT_SETTINGS", OF_APP), (S + "APP_LOCALE_SETTINGS", OF_APP),
    ("android.intent.action.MANAGE_APP_PERMISSIONS", f"--es android.intent.extra.PACKAGE_NAME {victim}"),
    ("android.intent.action.MANAGE_APP_PERMISSION", f"--es android.intent.extra.PACKAGE_NAME {victim} --es android.intent.extra.PERMISSION_GROUP_NAME android.permission-group.CAMERA"),
    ("android.intent.action.AUTO_REVOKE_PERMISSIONS", OF_APP), ("android.intent.action.UNINSTALL_PACKAGE", OF_APP),
    # Dialogs and panels
    (S + "panel.action.INTERNET_CONNECTIVITY", ""), (S + "panel.action.WIFI", ""), (S + "panel.action.VOLUME", ""), (S + "panel.action.NFC", ""),
    (S + "WIFI_ADD_NETWORKS", ""), ("android.net.wifi.action.REQUEST_SCAN_ALWAYS_AVAILABLE", ""),
    ("android.bluetooth.adapter.action.REQUEST_ENABLE", ""), ("android.bluetooth.adapter.action.REQUEST_DISCOVERABLE", ""),
    ("android.app.role.action.REQUEST_ROLE", "--es android.intent.extra.ROLE_NAME android.app.role.BROWSER"),
    # Keyboard, language, print, time, accounts, users
    (S + "INPUT_METHOD_SETTINGS", ""), (S + "INPUT_METHOD_SUBTYPE_SETTINGS", ""), (S + "HARD_KEYBOARD_SETTINGS", ""),
    (S + "LOCALE_SETTINGS", ""), (S + "ACTION_PRINT_SETTINGS", ""), (S + "DATE_SETTINGS", ""), (S + "ADD_ACCOUNT_SETTINGS", ""),
    (S + "SYNC_SETTINGS", ""), (S + "USER_SETTINGS", ""), ("com.android.settings.TTS_SETTINGS", ""), ("com.android.credentials.INSTALL", ""),
    ("android.credentials.INSTALL", ""), ("android.app.action.SET_NEW_PASSWORD", ""), (S + "HOME_SETTINGS", ""), (S + "CAST_SETTINGS", ""),
    (S + "EDIT_EMERGENCY_INFO", ""), ("android.os.storage.action.MANAGE_STORAGE", ""), ("android.intent.action.SET_WALLPAPER", ""),
    ("android.service.wallpaper.LIVE_WALLPAPER_CHOOSER", ""), (S + "SEARCH_SETTINGS", ""), (S + "DISPLAY_SETTINGS", ""),
]


def top():
    lines = [line for line in shell("dumpsys activity activities").splitlines() if "ResumedActivity" in line]
    found = re.search(r"u0 ([\w.]+)/([\w.$]+)", lines[0]) if lines else None
    return found.groups() if found else ("?", "")


def words():
    return " | ".join(dict.fromkeys(word for node in nodes() for word in sorted(node.words)))[:260]


def try_(action, extras="", component=""):
    shell("input keyevent HOME")
    if not until(lambda: on_top("HomeActivity"), 10):
        shell("cmd statusbar collapse; input keyevent BACK; input keyevent HOME")
        time.sleep(2)
    answer = shell(f"am start -W {'-n ' + component if component else '-a ' + action} {extras}")
    name = component or action
    if re.search("unable to resolve|does not exist|Permission Denial|Error type", answer):
        print(f"none  {name}")
        return
    time.sleep(3)
    package, page = top()
    if package == APP:
        print(f"shut  {name}")
    elif "ActionDisabledByAdmin" in page:
        print(f"shut  {name}: Android says no")
    else:
        count = len(opened)
        opened.append(name)
        shot(f"door-{count:02}")
        print(f"OPEN  {name}: {package}/{page} [{count:02}]\n        {words()}", flush=True)


opened = []
owner = "?"
say("Known ways")
for action, extras in KNOWN:
    try_(action, extras)

say('Does "Always" outlive the reset')


def chooser(intent):
    shell("input keyevent HOME")
    time.sleep(1)
    shell(f"am start {intent}")
    time.sleep(3)
    return "ResolverActivity" in top()[1]


for intent in ("-a android.intent.action.PICK -t image/*", "-a android.media.action.IMAGE_CAPTURE", "-a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT x",
               "-a android.intent.action.SENDTO -d smsto:123", "-a android.intent.action.GET_CONTENT -t image/*", "-a android.intent.action.VIEW -d geo:0,0", "-a android.intent.action.WEB_SEARCH --es query x"):
    if not chooser(intent):
        print(f"note  no choice: {intent}: {top()}")
        continue
    always = find("Always", "ALWAYS")
    print(f"note  choice for {intent}: {words()}")
    if always and not always.clickable or not always:
        listed = [node for node in nodes() if node.clickable and node.words and not node.words & {"Always", "ALWAYS", "Just once", "JUST ONCE"}]
        if listed:
            shell(f"input tap {listed[-1].x} {listed[-1].y}")
            time.sleep(1)
            always = find("Always", "ALWAYS")
    if not always:
        continue
    shell(f"input tap {always.x} {always.y}")
    time.sleep(2)
    kept = not chooser(intent)
    print(f"note  the choice is kept in the session: {kept}, now {top()}")
    hook("reset")
    time.sleep(2)
    until(reset_done, 120)
    time.sleep(6)
    print(f"{'ok   ' if chooser(intent) else 'FAIL '} after the reset Android asks again: {top()}")
    break

say("Every other action that sounds like settings")
table = shell("dumpsys package r activity")
seen = {action for action, _ in KNOWN}
for block in re.split(r"\n(?=      \S+:\n)", table[table.find("Non-Data Actions:"):]):
    action = re.match(r"\s*(\S+):\n", block)
    if not action or action.group(1) in seen:
        continue
    packages = set(re.findall(r"\b[0-9a-f]+ ([\w.]+)/", block)) - {APP, "com.android.settings"}
    if packages and re.search("SETTING|PREFERENCE|MANAGE|CREDENTIAL|ROLE|WALLPAPER|ACCOUNT|PRINT|REQUEST_|PERMISSION|SAFETY|CONFIG|SETUP", action.group(1).upper()):
        seen.add(action.group(1))
        if not re.search("SHUTDOWN|REBOOT|DEMO", action.group(1)) and "gms" not in action.group(1) and len(seen) < 260:  # those of Google's services are known
            try_(action.group(1))

say("Settings of the keyboards and other parts of Android, page by page")
pages = []
for line in shell("ime list -a").splitlines():
    if found := re.search(r"mSettingsActivityName=([\w.$]+)", line):
        pages.append(f"{owner}/{found.group(1)}")
    elif found := re.search(r"packageName=([\w.]+)", line):
        owner = found.group(1)
for package in re.findall(r"package:(\S+)", shell("pm list packages -s")):
    if package in (APP, "com.android.settings", victim):
        continue
    names = set(re.findall(rf"\b{re.escape(package)}/([\w.$]*(?:Settings|Preference)[\w.$]*Activity)\b", shell(f"dumpsys package {package}")))
    pages += [f"{package}/{name}" for name in sorted(names)[:4]]
for page in list(dict.fromkeys(pages))[:90]:
    try_("", component=page)

say("Rules in force")
print(shell("dumpsys user | grep -A40 -m1 'Effective restrictions'"))
print(f"note  {len(opened)} doors to look at")
print("note  gaps the admin sees:", hook("gaps"))
end()
