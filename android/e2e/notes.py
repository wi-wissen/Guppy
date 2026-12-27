#!/usr/bin/env python3
"""Trial: what arrives of the notifications of other apps while the status bar is closed."""
import glob, os, subprocess, tempfile, time
from tablet import APP, adb, check, end, find, hook, on_top, reset_done, said, say, set_up, shell, state, until

SENDER = "org.localsend.localsend_app"
folder = tempfile.mkdtemp()
JAVA = """package org.localsend.localsend_app;
import android.app.*; import android.content.*; import android.os.*; import android.util.Log;
public class Main extends Activity {
  public static class Button extends BroadcastReceiver { public void onReceive(Context c, Intent i) { Log.i("Sender", "button " + i.getStringExtra("which")); c.getSystemService(NotificationManager.class).cancel(1); } }
  public static class Post extends BroadcastReceiver { public void onReceive(Context c, Intent i) {
    NotificationManager m = c.getSystemService(NotificationManager.class);
    int level = i.getIntExtra("level", 4); String text = i.getStringExtra("text");
    if (i.getBooleanExtra("cancel", false)) { m.cancelAll(); return; }
    m.createNotificationChannel(new NotificationChannel("c" + level, "Channel " + level, level));
    PendingIntent open = PendingIntent.getActivity(c, 1, new Intent(c, Main.class).putExtra("from", "note"), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    Notification.Builder b = new Notification.Builder(c, "c" + level).setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Anna sends").setContentText(text).setContentIntent(open).setAutoCancel(true);
    for (String w : new String[]{"Accept", "Decline"}) b.addAction(new Notification.Action.Builder(null, w, PendingIntent.getBroadcast(c, w.hashCode(), new Intent(c, Button.class).putExtra("which", w), PendingIntent.FLAG_IMMUTABLE)).build());
    if (i.getBooleanExtra("full", false)) b.setFullScreenIntent(open, true).setCategory(Notification.CATEGORY_CALL);
    m.notify(1, b.build()); Log.i("Sender", "posted " + text + " enabled=" + m.areNotificationsEnabled()); } }
  protected void onCreate(Bundle b) { super.onCreate(b); Log.i("Sender", "opened from " + getIntent().getStringExtra("from")); }
}"""
MANIFEST = f"""<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{SENDER}">
<uses-sdk android:minSdkVersion="30" android:targetSdkVersion="34"/><uses-permission android:name="android.permission.POST_NOTIFICATIONS"/><uses-permission android:name="android.permission.USE_FULL_SCREEN_INTENT"/>
<application android:label="LocalSend"><activity android:name=".Main" android:exported="true" android:launchMode="singleTop"><intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter></activity>
<receiver android:name=".Main$Post" android:exported="true"/><receiver android:name=".Main$Button" android:exported="false"/></application></manifest>"""


def newest(pattern):
    return sorted(glob.glob(os.environ["ANDROID_HOME"] + pattern), key=lambda p: [int(n) for n in "".join(c if c.isdigit() else " " for c in p.split("/")[-2]).split()] or [0])[-1]


def build():
    f = lambda name: f"{folder}/{name}"
    os.makedirs(f("src/org/localsend/localsend_app")); os.makedirs(f("classes"))
    open(f("src/org/localsend/localsend_app/Main.java"), "w").write(JAVA); open(f("AndroidManifest.xml"), "w").write(MANIFEST)
    jar = newest("/platforms/*/android.jar"); run = lambda *a: subprocess.run(a, check=True)
    run("javac", "-source", "11", "-target", "11", "-nowarn", "-classpath", jar, "-d", f("classes"), f("src/org/localsend/localsend_app/Main.java"))
    run(newest("/build-tools/*/d8"), "--lib", jar, "--min-api", "30", "--output", folder, *glob.glob(f("classes") + "/**/*.class", recursive=True))
    run(newest("/build-tools/*/aapt2"), "link", "-o", f("bare.apk"), "--manifest", f("AndroidManifest.xml"), "-I", jar)
    subprocess.run(["zip", "-q", "-j", f("bare.apk"), f("classes.dex")], check=True)
    run(newest("/build-tools/*/zipalign"), "-f", "4", f("bare.apk"), f("app.apk"))
    run("keytool", "-genkeypair", "-keystore", f("k.p12"), "-storepass", "e2e-test", "-alias", "e2e", "-keyalg", "RSA", "-dname", "CN=e2e")
    run(newest("/build-tools/*/apksigner"), "sign", "--ks", f("k.p12"), "--ks-pass", "pass:e2e-test", f("app.apk"))
    return f("app.apk")


def playing():
    return shell("dumpsys audio | grep -i 'state:started' | cut -c1-230").strip()


def post(text, level=4, more="", new=True):
    if new:
        shell(f"am broadcast -n '{SENDER}/.Main$Post' --ez cancel true"); time.sleep(1)
    shell("logcat -c; logcat -b events -c")
    out = shell(f"am broadcast -n '{SENDER}/.Main$Post' --es text {text} --ei level {level} {more}")
    time.sleep(3)
    log = shell("logcat -d -v brief -s NoteTrial Sender")
    alert = shell("logcat -b events -d | grep -E 'notification_alert|notification_enqueue|notification_canceled' | cut -c1-260")
    print(f"--- {text}\n{log.strip()}\n{alert.strip()}\nplaying: {playing()}\nfront: {shell('dumpsys activity activities | grep ResumedActivity | head -1').strip()}", flush=True)
    return log


apk = build()
adb("wait-for-device"); until(lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
print(adb("install", "-r", "-g", apk))
set_up({"device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password"}}, os.environ["GUPPY_APK"])
check("ready", until(reset_done, 180), state())
shell(f"pm grant {SENDER} android.permission.POST_NOTIFICATIONS")
time.sleep(3)
print("disabled:", shell("dumpsys statusbar | grep -iE 'mDisabled|disable1|what' | head -8"))
say("Kinds")
for level in (4, 3, 2, 1):
    log = post(f"level{level}", level)
    check(f"importance {level} arrives", f"text=level{level}" in log, log)
shell(f"am broadcast -n '{SENDER}/.Main$Post' --ez cancel true")
post("first"); log = post("second", new=False); print("an update of the same notification arrives:", "text=second" in log)
say("Buttons")
post("buttons")
shell("logcat -c"); print(hook("note", "--ei action 0")); time.sleep(2); log = shell("logcat -d -v brief -s Sender"); check("a button works", "button Accept" in log, log)
post("tap")
shell("logcat -c"); print(hook("note", "--ei action -1")); time.sleep(3); log = shell("logcat -d -v brief -s Sender ActivityTaskManager")
check("a tap opens the app", on_top(SENDER) and "opened from note" in log, log)
shell("input keyevent HOME"); time.sleep(2)
post("fullscreen", 4, "--ez full true"); print("full screen in front:", on_top(SENDER)); shell("input keyevent HOME")
say("In other states")
hook("lock"); time.sleep(3); log = post("locked"); check("arrives behind the lock page", "text=locked" in log); hook("unlock"); time.sleep(3)
hook("kiosk", f"--es package com.android.settings,{SENDER} --ei minutes 5"); time.sleep(4); log = post("kiosk"); check("arrives in the kiosk", "text=kiosk" in log); hook("kiosk_end"); time.sleep(4)
say("Permission")
print("denied:", hook("notes_of", f"--es package {SENDER} --ei state 2")); time.sleep(1); log = post("denied"); check("without the permission nothing arrives", "text=denied" not in log, log)
print("granted:", hook("notes_of", f"--es package {SENDER} --ei state 1")); time.sleep(1); log = post("granted"); check("with it again", "text=granted" in log, log)
say("Timer")
CLOCK = "com.google.android.deskclock"
def timer(name):
    shell(f"am force-stop {CLOCK}; logcat -c; logcat -b events -c; input keyevent HOME; am start -a android.intent.action.SET_TIMER --ei android.intent.extra.alarm.LENGTH 10 --ez android.intent.extra.alarm.SKIP_UI true")
    time.sleep(4); shell("input keyevent HOME")
    heard = until(lambda: "USAGE_ALARM" in playing(), 20)
    print(f"TIMER {name}: heard={heard} playing={playing()}\n", shell("logcat -d -v brief -s NoteTrial; logcat -b events -d | grep -E 'notification_(alert|enqueue).*deskclock' | cut -c1-240; dumpsys activity activities | grep ResumedActivity | head -1"), flush=True)
    print(hook("note", "--ei action 0") if False else "", shell(f"am force-stop {CLOCK}"))
timer("as it comes")
if shell("getprop ro.build.version.sdk").strip() >= "33":
    print("deny", hook("notes_of", f"--es package {CLOCK} --ei state 2")); time.sleep(2); timer("without the permission")
    print("grant", hook("notes_of", f"--es package {CLOCK} --ei state 1")); time.sleep(2); timer("with it again")
say("A full screen while an app is in front")
shell("am start -a android.intent.action.VIEW -d https://example.org com.android.chrome"); time.sleep(5)
post("fullscreen2", 4, "--ez full true"); print("full screen in front:", on_top(SENDER)); shell("input keyevent HOME")
say("Listener")
print(shell(f"cmd notification allow_listener {APP}/.capture.NoteTrialListener; settings get secure enabled_notification_listeners")); time.sleep(3)
log = post("listener"); shell(f"am broadcast -n '{SENDER}/.Main$Post' --ez cancel true"); time.sleep(2); print(shell("logcat -d -v brief -s NoteTrial"))
end()
