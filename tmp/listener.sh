#!/usr/bin/env bash
A=io.github.wi_wissen.goldfish; L=$A/.notices.NoticeListener
look() { echo "$1 setting=$(adb shell settings get secure enabled_notification_listeners | tr -d '\r') | dump=$(adb shell dumpsys notification 2>/dev/null | tr -d '\r' | grep -iE "$A" | grep -iE 'approved|allowed|Listener' | head -4 | tr -s ' ' | tr '\n' ';' | cut -c1-500)"; }
echo "API $(adb shell getprop ro.build.version.sdk)"
adb install -r "$GUPPY_APK"; look before
for round in 1 2; do
  echo "allow: $(adb shell "cmd notification allow_listener $L; echo exit \$?" 2>&1)"; for t in 0 1 2 5 10; do sleep $t; look "allow +$t"; done
  echo "disallow: $(adb shell "cmd notification disallow_listener $L; echo exit \$?" 2>&1)"; for t in 0 1 2 5 10; do sleep $t; look "disallow +$t"; done
done
