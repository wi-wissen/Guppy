P=dev.daijro.honeydew
adb install -g "$1"
for turn in 1 2 3; do
  adb logcat -c; adb logcat -b crash -c
  adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null
  sleep 25
  echo "== turn $turn: pid $(adb shell pidof $P), in front: $(adb shell dumpsys activity activities | grep -m1 ResumedActivity)"
  if [ -z "$(adb shell pidof $P)" ]; then
    adb shell logcat -d -b crash -v brief | head -45
    adb shell logcat -d -v brief | grep -iE "honeydew|rust|panick|EGL|gles|audio.*(error|fail)|abort|ndk_translation" | grep -v "ActivityTaskManager\|PackageManager" | tail -60
  else
    adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png s.png >/dev/null; echo "picture $(wc -c < s.png) bytes"
  fi
  adb shell am force-stop $P
done
