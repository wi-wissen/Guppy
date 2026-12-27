# Trial, not for main: titles and sizes of the pages of the app for permissions.
page() { sh_ dumpsys activity activities | grep -E -m1 'ResumedActivity' | grep -oE '[a-z0-9_.]+/[A-Za-z0-9_.$]+' | head -1; }
events() { sh_ logcat -d -v time -s GuppyTrial | grep -v beginning | sed 's/^.*GuppyTrial[^:]*: //' | uniq | tail -60 | cut -c1-400 | sed 's/^/      : /'; }
say "Trial: $(sh_ getprop ro.build.version.release)"
sh_ setprop debug.guppy.filter off
sh_ logcat -c
sh_ settings put secure enabled_accessibility_services "''"; sleep 10; events
go() { sh_ logcat -c; sh_ am start "$@" >/dev/null 2>&1; sleep 5; echo "note  $*: $(page)"; events; sh_ input keyevent HOME; sleep 2; }
go -a android.intent.action.SAFETY_CENTER
go -a android.intent.action.MANAGE_PERMISSIONS
go -a android.settings.MANAGE_DEFAULT_APPS_SETTINGS
go -a android.intent.action.REVIEW_PERMISSION_USAGE
go -a android.intent.action.MANAGE_UNUSED_APPS
go -a android.intent.action.MANAGE_APP_PERMISSIONS --es android.intent.extra.PACKAGE_NAME com.android.chrome
go -n $APP/.E2eFieldActivity --ez ask true
