#!/usr/bin/env bash
# Keeps SurfaceFlinger from sampling colours of the screen, which kills it on this emulator. Also after a restart.
sh_() { timeout 30 adb shell "$@" 2>&1 | tr -d '\r'; }
timeout 30 adb root >/dev/null 2>&1; sleep 3; timeout 60 adb wait-for-device
P=debug.sf.region_sampling; BIG=9000000000000000
sh_ "printf '$P%s=%s\n' _period_ns $BIG _timer_timeout_ns $BIG > /data/local.prop; chmod 644 /data/local.prop; setprop ${P}_period_ns $BIG; setprop ${P}_timer_timeout_ns $BIG"
sh_ "cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton"
sh_ "stop; sleep 2; setprop sys.boot_completed 0; start"
for _ in $(seq 100); do [ "$(sh_ getprop sys.boot_completed)" = 1 ] && break; sleep 3; done; sleep 10
echo "PREP $(sh_ getprop ${P}_period_ns) boot=$(sh_ getprop sys.boot_completed) nav=$(sh_ settings get secure navigation_mode)"
