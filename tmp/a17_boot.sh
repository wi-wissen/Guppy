#!/usr/bin/env bash
# Does this Android 17 image stay up by itself? No app of ours is involved.
IMAGE=$1 RAM=$2 GPU=$3 MORE=${4:-}
SDK=$ANDROID_HOME; SM=$SDK/cmdline-tools/latest/bin
export PATH="$SDK/platform-tools:$PATH" ANDROID_AVD_HOME="$HOME/avds"; mkdir -p "$ANDROID_AVD_HOME"
echo "IMAGE $IMAGE RAM $RAM GPU $GPU; host: $(nproc) cores, $(free -g | awk '/Mem/{print $2}') GB"
yes | $SM/sdkmanager --licenses >/dev/null 2>&1; $SM/sdkmanager --install emulator platform-tools "$IMAGE" >/dev/null 2>&1 || { echo "cannot install"; exit 0; }
curl -sSfo /tmp/e.zip https://dl.google.com/android/repository/emulator-linux_x64-17302827.zip || exit 1
sudo rm -rf "$SDK/emulator"; unzip -q /tmp/e.zip -d "$SDK"; "$SDK/emulator/emulator" -version 2>/dev/null | grep -m1 version
echo no | $SM/avdmanager create avd --force -n t --package "$IMAGE" --device pixel_tablet 2>&1 | tail -3
printf 'hw.cpu.ncore=4\nhw.ramSize=%sM\ndisk.dataPartition.size=8G\n' "$RAM" >> "$ANDROID_AVD_HOME/t.avd/config.ini" || exit 1
$SDK/emulator/emulator -avd t -no-window -gpu "$GPU" -no-snapshot -noaudio -no-boot-anim -camera-back none $MORE > /tmp/emu.log 2>&1 &
sh_() { timeout 30 adb shell "$@" 2>&1 | tr -d '\r'; }
timeout 300 adb wait-for-device; start=$SECONDS
until [ "$(sh_ getprop sys.boot_completed)" = 1 ] || [ $((SECONDS - start)) -gt 420 ]; do sleep 3; done
echo "boot_completed after $((SECONDS - start)) s: $(sh_ getprop ro.build.fingerprint)"
[ "$(sh_ getprop sys.boot_completed)" = 1 ] || { echo "RESULT $IMAGE $RAM $GPU: never booted"; tail -20 /tmp/emu.log; exit 1; }
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device
last=$(sh_ pidof system_server); echo "system_server is $last"; [[ $last =~ ^[0-9]+$ ]] || exit 1; deaths=0
for i in $(seq 1 40); do p=$(sh_ pidof system_server); [ -n "$last" ] && [ "$p" != "$last" ] && { deaths=$((deaths + 1)); echo "  $((SECONDS - start)) s: system_server $last -> $p"; }; last=$p; sleep 6; done
echo "RESULT $IMAGE $RAM $GPU: system_server changed $deaths times in 4 minutes"
sh_ "head -3 /proc/meminfo"
sh_ "logcat -d -b crash -v time" | head -70 | cut -c1-240
sh_ "logcat -d -b all -v time" | grep -E "Watchdog|WATCHDOG|FATAL EXCEPTION IN SYSTEM|lowmemorykiller|init.*(system_server|zygote).*(kill|exit|signal)|Fatal signal|am_wtf|SYSTEM_TOMBSTONE" | head -25 | cut -c1-240
sh_ "ls -t /data/tombstones | grep -v pb | head -3"; sh_ 'f=$(ls -t /data/tombstones/* | grep -v pb | head -1); [ -n "$f" ] && head -45 "$f"' | cut -c1-200
grep -iE "error|fatal" /tmp/emu.log | sort | uniq -c | head
grep -iE "feature|dma" /tmp/emu.log | head -5
[ "$deaths" = 0 ]
