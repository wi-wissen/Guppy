#!/usr/bin/env python3
"""Do the pure JVM modules use only what the oldest supported Android has? They are compiled against a JDK, so neither
the compiler nor Android's lint notices a call that exists only there. Android itself says it with an Error at run time.

    check-android-api.py API CLASSES...      for example 30 android/classroom/build/classes/kotlin/main

Needs a JDK ("javap") and the Android SDK (ANDROID_HOME), whose api-versions.xml knows since when everything exists.
Prints what is too new or unknown to Android, and ends with 1 then.
"""
import functools
import glob
import os
import re
import subprocess
import sys
import xml.etree.ElementTree

# D8 replaces these while it makes the APK.
REPLACED = ("java/lang/invoke/LambdaMetafactory", "java/lang/invoke/StringConcatFactory", "java/lang/invoke/MethodHandles")
# Android has it, but its list knows it only in a class that is not public.
MISSING_IN_THE_LIST = {"java/lang/StringBuilder.setLength:(I)V"}
REFERENCE = re.compile(r"= (Class|Fieldref|Methodref|InterfaceMethodref)\s+\S+\s+// +(\S+)")


def newest(pattern):
    files = glob.glob(os.environ["ANDROID_HOME"] + pattern)
    if not files:
        sys.exit(f"nothing at $ANDROID_HOME{pattern}")
    return max(files, key=lambda path: [int(n) for n in re.findall(r"\d+", path)])


def level(node, otherwise=1):
    return int(float(node.get("since", otherwise)))


api = int(sys.argv[1])
known = {node.get("name"): node for node in xml.etree.ElementTree.parse(newest("/platforms/*/data/api-versions.xml")).getroot()}


@functools.cache
def since(owner, member=None):
    """The API level from which on this exists, None: Android does not have it."""
    node = known.get(owner)
    if node is None:
        return None
    if member is None:
        return level(node)
    # A buffer or builder that returns itself: listed with the class it inherits the method from.
    name, _, result = member.partition(")")
    wanted = {member} | ({part.get("name") for part in node if part.get("name", "").startswith(name + ")")} if result else set())
    found = [max(level(node), level(part, level(node))) for part in node if part.tag in ("field", "method") and part.get("name") in wanted]
    for part in node:
        if part.tag in ("extends", "implements"):
            above = since(part.get("name"), member) or (result and inherited(part.get("name"), name))
            if above:
                found.append(max(above, level(part)))
    return min(found, default=None)


def inherited(owner, name):
    """The same method with another result, in [owner] or above it."""
    node = known.get(owner)
    if node is None:
        return None
    found = [level(part, level(node)) for part in node if part.tag == "method" and part.get("name").startswith(name + ")")]
    found += filter(None, (inherited(part.get("name"), name) for part in node if part.tag in ("extends", "implements")))
    return min(found, default=None)


wrong, count = {}, 0
for folder in sys.argv[2:]:
    classes = glob.glob(folder + "/**/*.class", recursive=True)
    if not classes:
        sys.exit(f"no classes in {folder}")
    listing = subprocess.run(["javap", "-v", "-p", *classes], stdout=subprocess.PIPE, text=True, check=True).stdout
    for kind, name in set(REFERENCE.findall(listing)):
        name = name.replace('"', "")
        owner, _, member = name.partition(".") if kind != "Class" else (name, "", "")
        if not owner.startswith(("java/", "javax/")) or owner in REPLACED or name in MISSING_IN_THE_LIST:
            continue
        count += 1
        member = member.split(":")[0] if kind == "Fieldref" else member.replace(":", "")
        exists = since(owner, member or None)
        if exists is None or exists > api:
            wrong[name] = exists

for name, exists in sorted(wrong.items()):
    print(f"{name}: {f'only from API {exists} on' if exists else 'not on Android'}")
print(f"{count} calls into the Java library, {len(wrong)} of them not on Android {api}")
sys.exit(1 if wrong else 0)
