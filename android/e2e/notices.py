#!/usr/bin/env python3
"""The notifications of the apps a school allows. Android's bar is closed, so Guppy shows them.

    GUPPY_APK      the test build
    ANDROID_HOME   the Android SDK, for two apps that notify
    GUPPY_OUT      directory for screenshots and logs (default: e2e-out)

For a fresh emulator. The listener is allowed in set_up, as the installer does it.
"""
import glob
import os
import subprocess
import tempfile
import time

from tablet import APP, Picture, adb, check, close, end, hook, on_top, reset_done, say, set_up, shell, shot, state, until

CHAT, GAME = "org.example.chat", "org.example.game"
LISTENER = f"{APP}/.notices.NoticeListener"
folder = tempfile.mkdtemp()
CODE = """package org.example.notes;
import android.app.*; import android.content.*; import android.os.Bundle; import android.util.Log;
public class Main extends Activity {
  public static class Pressed extends BroadcastReceiver {
    public void onReceive(Context c, Intent i) { Log.i("E2eNotes", "pressed " + i.getStringExtra("which")); }
  }
  public static class Post extends BroadcastReceiver {
    public void onReceive(Context c, Intent i) {
      NotificationManager m = c.getSystemService(NotificationManager.class);
      if (i.getBooleanExtra("cancel", false)) { m.cancelAll(); return; }
      int level = i.getIntExtra("level", 4), flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
      m.createNotificationChannel(new NotificationChannel("c" + level, "Channel " + level, level));
      PendingIntent open = PendingIntent.getActivity(c, 1, new Intent(c, Main.class).putExtra("from", "note"), flags);
      Notification.Builder b = new Notification.Builder(c, "c" + level).setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle("Class 7b").setContentText(i.getStringExtra("text")).setContentIntent(open).setAutoCancel(true)
        .setOnlyAlertOnce(i.getBooleanExtra("quiet", false)).setCategory(i.getStringExtra("kind"));
      if (i.getBooleanExtra("full", false))
        b.setFullScreenIntent(PendingIntent.getActivity(c, 2, new Intent(c, Main.class).putExtra("from", "full"), flags), true);
      for (String which : new String[]{"Accept", "Decline"})
        b.addAction(new Notification.Action.Builder(null, which, PendingIntent.getBroadcast(c, which.hashCode(), new Intent(c, Pressed.class).putExtra("which", which), flags)).build());
      m.notify(i.getIntExtra("id", 1), b.build());
    }
  }
  protected void onCreate(Bundle b) { super.onCreate(b); Log.i("E2eNotes", "opened from " + getIntent().getStringExtra("from")); }
}"""


def newest(pattern):
    return sorted(glob.glob(os.environ["ANDROID_HOME"] + pattern), key=lambda path: [int(n) for n in "".join(c if c.isdigit() else " " for c in path.split("/")[-2]).split()] or [0])[-1]


def app(package, label):
    """An app that notifies when it is told to. Both have the same code."""
    at = f"{folder}/{package}"
    os.makedirs(at)
    jar, tools = newest("/platforms/*/android.jar"), os.path.dirname(newest("/build-tools/*/aapt2"))
    run = lambda *command: subprocess.run(command, check=True, stderr=subprocess.DEVNULL if command[0] == "keytool" else None)
    with open(f"{at}/Main.java", "w", encoding="utf-8") as f:
        f.write(CODE)
    with open(f"{at}/AndroidManifest.xml", "w", encoding="utf-8") as f:
        f.write(f"""<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{package}">
            <uses-sdk android:minSdkVersion="30" android:targetSdkVersion="34" /><uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
            <uses-permission android:name="android.permission.USE_FULL_SCREEN_INTENT" />
            <application android:label="{label}"><activity android:name="org.example.notes.Main" android:exported="true" android:launchMode="singleTop">
            <intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter></activity>
            <receiver android:name="org.example.notes.Main$Post" android:exported="true" /><receiver android:name="org.example.notes.Main$Pressed" android:exported="false" />
            </application></manifest>""")
    run("javac", "-source", "11", "-target", "11", "-nowarn", "-classpath", jar, "-d", f"{at}/classes", f"{at}/Main.java")
    run(f"{tools}/d8", "--lib", jar, "--min-api", "30", "--output", at, *glob.glob(f"{at}/classes/**/*.class", recursive=True))
    run(f"{tools}/aapt2", "link", "-o", f"{at}/bare.apk", "--manifest", f"{at}/AndroidManifest.xml", "-I", jar)
    run("zip", "-q", "-j", f"{at}/bare.apk", f"{at}/classes.dex")
    run(f"{tools}/zipalign", "-f", "4", f"{at}/bare.apk", f"{at}/app.apk")
    if not os.path.exists(f"{folder}/key.p12"):
        run("keytool", "-genkeypair", "-keystore", f"{folder}/key.p12", "-storepass", "e2e-test", "-alias", "e2e", "-keyalg", "RSA", "-dname", "CN=e2e")
    run(f"{tools}/apksigner", "sign", "--ks", f"{folder}/key.p12", "--ks-pass", "pass:e2e-test", f"{at}/app.apk")
    return adb("install", "-r", f"{at}/app.apk")


def post(text, package=CHAT, more=""):
    shell(f"am broadcast -n '{package}/org.example.notes.Main$Post' --es text {text} {more}")


def at_android(package):
    """Android itself has a notification of this app."""
    return package in shell(f"dumpsys notification --noredact | grep -E 'NotificationRecord.*{package}'")


def there():
    return hook("notices")


def card(text):
    return f"card={text} " in there()


def listed(text):
    return text in there().split(" list=")[-1]


def place_of_card():
    """The colours below the top edge, where the card appears. uiautomator cannot look: it ends the accessibility
    service, and the card with it."""
    picture = Picture()
    dp = int(shell("wm density").split()[-1]) / 160
    return [picture.at(picture.width // 2 + int(x * dp), int(y * dp)) for x in range(-200, 201, 8) for y in range(80, 141, 4)]


def lies_on_top(before):
    """Icon and text of the card are there now. Its ground can have the colour of the wallpaper."""
    now = place_of_card()
    return sum(not close(a, b, 20) for a, b in zip(before, now)) / len(now) > 0.02


def log():
    return shell("logcat -d -v brief -s E2eNotes")


def may_notify(package):
    return "granted=true" in shell(f"dumpsys package {package} | grep 'POST_NOTIFICATIONS: granted'")


say("Setup")
adb("wait-for-device")
until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
API = int(shell("getprop ro.build.version.sdk"))
for package, label in ((CHAT, "Chat"), (GAME, "Game")):
    check(f"an app that notifies: {label}", "Success" in app(package, label))
allowed = {"apps": [{"package": CHAT, "source": "fdroid", "notifications": True}, {"package": GAME, "source": "fdroid"}]}
set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"}, "android.json": allowed}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())
shell(f"cmd notification disallow_listener {LISTENER}")
check("the access is gone for now", until(lambda: "bound=false" in there(), 20), there())
# The rights come a moment after the setup. Until then Android drops what the app says.
check("the allowed app has the right by now", until(lambda: API < 33 or may_notify(CHAT), 30))
post("early")
time.sleep(3)
check("without the access there is nothing", there() == "card=null list=[] bound=false", there())
shell(f"cmd notification allow_listener {LISTENER}")
check("Android connects the service", until(lambda: "bound=true" in there(), 20), there())
check("what was there already is in the list, without a card", until(lambda: listed("early"), 10) and card("null"), there())

say("Only what the school allows")
if API >= 33:
    check("the allowed app may notify", until(lambda: may_notify(CHAT), 20), shell(f"dumpsys package {CHAT} | grep POST_NOTIF"))
    check("the other one may not", not may_notify(GAME), shell(f"dumpsys package {GAME} | grep POST_NOTIF"))
    clock = "com.google.android.deskclock"
    if "package:" in shell(f"pm path {clock}"):
        check("the clock may", may_notify(clock), shell(f"dumpsys package {clock} | grep POST_NOTIF"))
post("hidden", GAME)
time.sleep(4)
check("the other app is not shown", not listed("hidden") and not card("hidden"), there())
if API >= 33:  # before, Android has it and nobody can see it
    check("nor does Android have it", not at_android(GAME), shell("dumpsys notification --noredact | grep NotificationRecord"))
post("hello")
check("a card of the allowed one comes", until(lambda: card("hello"), 10), there())
shot("notices-card-anywhere")
check("and goes by itself", until(lambda: card("null"), 20), there())
check("the list has it", listed("hello"), there())
post("low", more="--ei level 2 --ei id 2")
check("a quiet one is in the list only", until(lambda: listed("low"), 10) and not card("low"), there())
post("none", more="--ei level 1 --ei id 3")
time.sleep(3)
check("the lowest kind is nowhere", not listed("none"), there())

say("Updates and removals")
post("changed", more="--ez quiet true")
check("an update takes the place of the first", until(lambda: listed("changed"), 10) and not listed("hello"), there())
check("silently, if the app wants it so", not card("changed"), there())
shell(f"am broadcast -n '{CHAT}/org.example.notes.Main$Post' --ez cancel true")
check("a removal removes it", until(lambda: "list=[]" in there(), 10), there())

say("Tap and buttons")
post("press")
until(lambda: listed("press"), 10)
shell("logcat -c")
hook("notice", "--ei action 1")
check("a button works", until(lambda: "pressed Decline" in log(), 10), log())
hook("notice")
check("a tap opens the app", until(lambda: "opened from note" in log() and on_top(CHAT), 15), log())
check("and the notification is gone", until(lambda: not listed("press"), 10), there())
shell("input keyevent KEYCODE_HOME")

say("A page nobody asked for")
# Android 11 opens the page of a full-screen notification while the screen is off, and no later version lets the app notify.


def full(more=""):
    """Whether Android opened the page, and whether it is still in front."""
    shell(f"am broadcast -n '{GAME}/org.example.notes.Main$Post' --ez cancel true")
    shell(f"am force-stop {GAME}; input keyevent KEYCODE_WAKEUP; input keyevent KEYCODE_HOME")
    time.sleep(2)
    shell("input keyevent KEYCODE_SLEEP")
    time.sleep(3)
    shell("logcat -c")
    post("full", GAME, f"--ez full true --ei id 8 {more}")
    time.sleep(6)
    found = "opened from full" in log(), on_top(GAME)
    shell("input keyevent KEYCODE_WAKEUP")
    return found


found = full()
check("Android 11 opens it, later versions do not", found[0] == (API < 33), found)
check("it does not stay in front", not found[1], found)
if API < 33:
    found = full("--es kind call")
    check("a call does", found == (True, True), found)
    shell(f"am force-stop {GAME}")
shell("input keyevent KEYCODE_HOME")

say("Where nothing may lie above")
hook("lock")
time.sleep(3)
post("locked", more="--ei id 5")
time.sleep(4)
check("no card on the lock page", card("null"), there())
hook("unlock")
check("the list has it afterwards", until(lambda: listed("locked"), 10), there())
hook("kiosk", "--es package com.android.settings --ei minutes 5")
time.sleep(3)
post("kiosk", more="--ei id 6")
time.sleep(4)
check("nothing in the kiosk of another app", "card=null list=[]" in there(), there())
hook("kiosk_end")
time.sleep(2)
hook("kiosk", f"--es package {CHAT} --ei minutes 5")
time.sleep(3)
before = place_of_card()
post("inside", more="--ei id 7")
check("in a kiosk with this app Guppy shows a card", until(lambda: card("inside"), 10), there())
check("which lies above everything", until(lambda: lies_on_top(before), 8), "nothing has changed")
shot("notices-card")
check("and goes by itself", until(lambda: card("null"), 20), there())
hook("kiosk_end")

say("The next person")
last = state().get("reset_time")
hook("reset")
check("the reset runs", until(lambda: state().get("reset_time") != last and reset_done(), 120), state())
check("nothing is left", "card=null list=[]" in there(), there())
check("nor at Android itself", CHAT not in shell(f"dumpsys notification --noredact | grep 'NotificationRecord.*{CHAT}'"))
check("the service is still there", until(lambda: "bound=true" in there(), 20), there())
check("nothing of it is in the log", not any(it in shell("logcat -d -v brief -s Guppy:* GuppyE2e:*") for it in ("hello", "changed", "locked")))
shell(f"cmd notification disallow_listener {LISTENER}")
check("without the access it ends", until(lambda: "bound=false" in there(), 20), there())
end()
