#!/usr/bin/env bash
adb wait-for-device; sleep 20
sh_() { adb shell "$@" 2>&1 | tr -d '\r'; }
echo "IMAGE $(sh_ getprop ro.build.fingerprint)"
echo "google packages: $(sh_ pm list packages | grep -iE 'google|gms|vending|chrome' | tr '\n' ' ')"
echo "webview: $(sh_ dumpsys webviewupdate | grep -iE 'Current WebView package|Valid package|versionName' | tr '\n' ' ')"
echo "browser: $(sh_ cmd package resolve-activity --brief -a android.intent.action.VIEW -d https://example.org | tail -1)"
echo "launchable: $(sh_ cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | grep / | tr '\n' ' ')"
echo "persistent data block: $(sh_ service check persistent_data_block) / $(sh_ getprop ro.frp.pst)"
