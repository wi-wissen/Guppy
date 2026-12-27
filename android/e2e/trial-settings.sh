# Trial, not for main: which events does the accessibility service get from the safety centre?
page() { sh_ dumpsys activity activities | grep -E -m1 'ResumedActivity' | grep -oE '[a-z0-9_.]+/[A-Za-z0-9_.$]+' | head -1; }
events() { sh_ logcat -d -v time -s GuppyTrial | grep -v beginning | tail -40 | cut -c1-260 | sed 's/^/      : /'; }
for filter in on off; do
    say "Trial: $(sh_ getprop ro.build.version.release), filter $filter"
    sh_ setprop debug.guppy.filter $filter
    sh_ settings put secure enabled_accessibility_services "''"; sleep 8
    for page in SECURITY_SETTINGS PRIVACY_SETTINGS MANAGE_ALL_APPLICATIONS_SETTINGS; do
        sh_ logcat -c; sh_ am start -a android.settings.$page >/dev/null 2>&1; sleep 5
        echo "note  $page: $(page)"; events
        sh_ input keyevent HOME; sleep 2
    done
    for action in android.intent.action.SAFETY_CENTER android.intent.action.MANAGE_PERMISSIONS android.settings.MANAGE_DEFAULT_APPS_SETTINGS; do
        sh_ logcat -c; sh_ am start -a $action >/dev/null 2>&1; sleep 5
        echo "note  $action: $(page)"; events
        sh_ input keyevent HOME; sleep 2
    done
done
