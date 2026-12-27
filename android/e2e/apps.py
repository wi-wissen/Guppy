"""Two small apps for the trial: an owner of the device that has no other right, and an app of a pupil."""
import glob, os, subprocess, tempfile

folder = tempfile.mkdtemp()
OWNER, GUEST, OTHER = "org.example.owner", "org.example.guest", "org.example.other"
OWNER_CODE = r"""package org.example.owner;
import android.app.*; import android.app.admin.*; import android.content.*; import android.content.pm.*; import android.graphics.*; import android.hardware.display.*;
import android.os.*; import android.util.Log; import android.view.*; import android.widget.TextView; import java.util.*;
public class Main extends Activity {
  static boolean pin; static Main now;
  static String say(Object it) { Log.i("Owner", "" + it); return "" + it; }
  protected void onCreate(Bundle b) { super.onCreate(b); TextView t = new TextView(this); t.setText("Start screen of the owner"); t.setTextSize(30); t.setPadding(80, 200, 0, 0); t.setBackgroundColor(0xffd0e0ff); setContentView(t); }
  protected void onResume() { super.onResume(); now = this; follow(); }
  void follow() {
    int mode = getSystemService(ActivityManager.class).getLockTaskModeState();
    try { if (pin && mode == 0) startLockTask(); if (!pin && mode != 0) stopLockTask(); } catch (Exception e) { say("pin " + e); }
  }
  public static class Admin extends DeviceAdminReceiver { }
  public static class Do extends BroadcastReceiver {
    static final List<View> pills = new ArrayList<>();
    public void onReceive(Context c, Intent i) {
      String what = i.getStringExtra("do"), answer;
      try { answer = act(c.getApplicationContext(), what, i.getStringExtra("arg") == null ? "" : i.getStringExtra("arg"), i.getIntExtra("n", 0)); }
      catch (Throwable e) { Throwable t = e.getCause() == null ? e : e.getCause(); answer = "ERROR " + t.getClass().getSimpleName() + ": " + t.getMessage(); }
      say(what + " -> " + answer); setResult(1, answer, null);
    }
    String act(Context c, String what, String arg, int n) throws Exception {
      DevicePolicyManager d = c.getSystemService(DevicePolicyManager.class); ComponentName a = new ComponentName(c, Admin.class);
      PackageManager pm = c.getPackageManager();
      switch (what) {
        case "home": IntentFilter f = new IntentFilter(Intent.ACTION_MAIN); f.addCategory(Intent.CATEGORY_HOME); f.addCategory(Intent.CATEGORY_DEFAULT);
          d.addPersistentPreferredActivity(a, f, new ComponentName(c, Main.class)); return "ok";
        case "packages": d.setLockTaskPackages(a, arg.split(",")); return Arrays.toString(d.getLockTaskPackages(a));
        case "features": d.setLockTaskFeatures(a, n); return "" + d.getLockTaskFeatures(a);
        case "pin": pin = n == 1; new Handler(Looper.getMainLooper()).post(() -> { if (now != null) now.follow(); }); return "ok";
        case "mode": return "" + c.getSystemService(ActivityManager.class).getLockTaskModeState();
        case "bar": return "" + d.setStatusBarDisabled(a, n == 1);
        case "keyguard": return "" + d.setKeyguardDisabled(a, n == 1);
        case "restrict": StringBuilder bad = new StringBuilder(); for (String key : arg.split(",")) try { if (n == 1) d.addUserRestriction(a, key); else d.clearUserRestriction(a, key); } catch (Exception e) { bad.append(key + " " + e.getMessage() + ";"); } return "refused: " + bad;
        case "suspend": return "not possible: " + Arrays.toString(d.setPackagesSuspended(a, arg.split(","), n == 1));
        case "op": AppOpsManager.class.getMethod("setMode", String.class, int.class, String.class, int.class).invoke(c.getSystemService(AppOpsManager.class), arg.split(",")[0], pm.getPackageUid(arg.split(",")[1], 0), arg.split(",")[1], n);
          return "ok, may draw " + android.provider.Settings.canDrawOverlays(c);
        case "deny": int done = 0; List<String> no = new ArrayList<>(); List<String> keep = Arrays.asList(arg.split(","));
          for (PackageInfo p : pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)) {
            if (p.requestedPermissions == null || !Arrays.asList(p.requestedPermissions).contains("android.permission.POST_NOTIFICATIONS") || keep.contains(p.packageName)) continue;
            boolean ok = false; try { ok = d.setPermissionGrantState(a, p.packageName, "android.permission.POST_NOTIFICATIONS", DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED); } catch (Exception e) { }
            boolean still = pm.checkPermission("android.permission.POST_NOTIFICATIONS", p.packageName) == PackageManager.PERMISSION_GRANTED;
            if (ok && !still) done++; else no.add(p.packageName + (ok ? "(still granted)" : ""));
          } return "denied " + done + ", not: " + no;
        case "pill": for (View v : pills) try { ((WindowManager) v.getTag()).removeView(v); } catch (Exception e) { } pills.clear(); if (n == 0) return "gone";
          StringBuilder on = new StringBuilder();
          for (Display s : c.getSystemService(DisplayManager.class).getDisplays()) {
            Context w = c.createDisplayContext(s); if (Build.VERSION.SDK_INT >= 31) w = w.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
            TextView t = new TextView(w); t.setText("PILL"); t.setTextSize(20); t.setTextColor(0xffffffff); t.setBackgroundColor(0xffff00ff); t.setPadding(60, 20, 60, 20);
            WindowManager.LayoutParams p = new WindowManager.LayoutParams(400, 120, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
            p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL; p.y = 200; p.setTitle("PILL" + s.getDisplayId());
            WindowManager m = w.getSystemService(WindowManager.class); t.setTag(m); m.addView(t, p); pills.add(t); on.append(s.getDisplayId() + " ");
          } return "shown on " + on;
      } return "unknown";
    }
  }
}"""
GUEST_CODE = r"""package org.example.guest;
import android.app.*; import android.content.*; import android.net.Uri; import android.os.*; import android.print.*; import android.provider.*; import android.util.Log; import android.widget.TextView;
public class Main extends Activity {
  public static class Post extends BroadcastReceiver { public void onReceive(Context c, Intent i) {
    NotificationManager m = c.getSystemService(NotificationManager.class); m.createNotificationChannel(new NotificationChannel("a", "News", 4));
    PendingIntent open = PendingIntent.getActivity(c, 1, new Intent(c, Main.class), PendingIntent.FLAG_IMMUTABLE);
    m.notify(i.getIntExtra("id", 1), new Notification.Builder(c, "a").setSmallIcon(android.R.drawable.stat_notify_chat).setContentTitle("Note of " + c.getPackageName()).setContentText("" + i.getStringExtra("text")).setContentIntent(open).build()); } }
  public static class Work extends Service { public IBinder onBind(Intent i) { return null; } public int onStartCommand(Intent i, int a, int b) {
    getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("f", "Work", 3));
    startForeground(9, new Notification.Builder(this, "f").setSmallIcon(android.R.drawable.stat_sys_upload).setContentTitle("Work of " + getPackageName()).build()); return START_NOT_STICKY; } }
  protected void onCreate(Bundle b) { super.onCreate(b); TextView t = new TextView(this); t.setText("App of a pupil " + getPackageName()); t.setTextSize(30); t.setPadding(80, 300, 0, 0); t.setBackgroundColor(0xffe0ffd0); setContentView(t); go(getIntent()); }
  protected void onNewIntent(Intent i) { super.onNewIntent(i); go(i); }
  void go(Intent i) { String what = i.getStringExtra("go"); if (what == null) return; boolean fresh = i.getBooleanExtra("task", false); Intent s = null; try {
    switch (what) {
      case "files": s = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"); break;
      case "content": s = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"); break;
      case "photos": s = new Intent("android.provider.action.PICK_IMAGES"); break;
      case "camera": s = new Intent(MediaStore.ACTION_IMAGE_CAPTURE); break;
      case "share": s = Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "x"), null); break;
      case "web": s = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org")); break;
      case "permission": requestPermissions(new String[]{"android.permission.CAMERA"}, 5); Log.i("Guest", "asked"); return;
      case "print": getSystemService(PrintManager.class).print("x", new PrintDocumentAdapter() { public void onLayout(PrintAttributes o, PrintAttributes n, CancellationSignal c, LayoutResultCallback r, Bundle e) { r.onLayoutFinished(new PrintDocumentInfo.Builder("x").build(), true); }
        public void onWrite(PageRange[] p, ParcelFileDescriptor d, CancellationSignal c, WriteResultCallback r) { r.onWriteFinished(p); } }, null); Log.i("Guest", "asked"); return;
      case "install": s = new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://x/y.apk"), "application/vnd.android.package-archive"); break;
      case "details": s = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())); break;
      case "notes": s = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()); break;
      default: s = new Intent(what);
    } if (fresh) startActivity(s.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); else startActivityForResult(s, 7); Log.i("Guest", "started " + what);
  } catch (Exception e) { Log.i("Guest", what + " ERROR " + e.getClass().getSimpleName() + " " + e.getMessage()); } }
}"""


def newest(pattern):
    return sorted(glob.glob(os.environ["ANDROID_HOME"] + pattern), key=lambda path: [int(n) for n in "".join(c if c.isdigit() else " " for c in path.split("/")[-2]).split()] or [0])[-1]


def build(package, code, inside, permissions=(), extra=()):
    at = f"{folder}/{package}"
    os.makedirs(f"{at}/res/xml")
    jar, tools = newest("/platforms/*/android.jar"), os.path.dirname(newest("/build-tools/*/aapt2"))
    run = lambda *command: subprocess.run(command, check=True, stderr=subprocess.DEVNULL if command[0] == "keytool" else None)
    source = code.split("package ")[1].split(";")[0]
    with open(f"{at}/Main.java", "w", encoding="utf-8") as f:
        f.write(code)
    with open(f"{at}/res/xml/admin.xml", "w", encoding="utf-8") as f:
        f.write("<device-admin><uses-policies><disable-keyguard-features /></uses-policies></device-admin>")
    with open(f"{at}/AndroidManifest.xml", "w", encoding="utf-8") as f:
        f.write(f"""<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{package}"><uses-sdk android:minSdkVersion="30" android:targetSdkVersion="34" />
            {"".join(f'<uses-permission android:name="android.permission.{it}" />' for it in permissions)}<queries><intent><action android:name="android.intent.action.MAIN" /></intent></queries>
            <application android:label="{package.split(".")[-1]}">{inside.replace("@", source).replace(chr(0), "@")}</application></manifest>""")
    run("javac", "-source", "11", "-target", "11", "-nowarn", "-classpath", jar, "-d", f"{at}/classes", f"{at}/Main.java")
    run(f"{tools}/d8", "--lib", jar, "--min-api", "30", "--output", at, *glob.glob(f"{at}/classes/**/*.class", recursive=True))
    run(f"{tools}/aapt2", "compile", "--dir", f"{at}/res", "-o", f"{at}/res.zip")
    run(f"{tools}/aapt2", "link", "-o", f"{at}/bare.apk", "--manifest", f"{at}/AndroidManifest.xml", "-I", jar, f"{at}/res.zip")
    run("zip", "-q", "-j", f"{at}/bare.apk", f"{at}/classes.dex")
    run(f"{tools}/zipalign", "-f", "4", f"{at}/bare.apk", f"{at}/app.apk")
    if not os.path.exists(f"{folder}/key.p12"):
        run("keytool", "-genkeypair", "-keystore", f"{folder}/key.p12", "-storepass", "e2e-test", "-alias", "e2e", "-keyalg", "RSA", "-dname", "CN=e2e")
    run(f"{tools}/apksigner", "sign", "--ks", f"{folder}/key.p12", "--ks-pass", "pass:e2e-test", f"{at}/app.apk")
    return f"{at}/app.apk"


def owner():
    return build(OWNER, OWNER_CODE, """<activity android:name="@.Main" android:exported="true" android:launchMode="singleTask" android:label="Owner"><intent-filter><action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.HOME" /><category android:name="android.intent.category.DEFAULT" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter></activity>
        <receiver android:name="@.Main$Do" android:exported="true" /><receiver android:name="@.Main$Admin" android:exported="true" android:permission="android.permission.BIND_DEVICE_ADMIN">
        <meta-data android:name="android.app.device_admin" android:resource="@xml/admin" /><intent-filter><action android:name="android.app.action.DEVICE_ADMIN_ENABLED" /></intent-filter></receiver>""".replace("@xml", "\0xml"),
        ("SYSTEM_ALERT_WINDOW", "QUERY_ALL_PACKAGES", "POST_NOTIFICATIONS"))


def guest(package):
    return build(package, GUEST_CODE, """<activity android:name="@.Main" android:exported="true" android:launchMode="singleTop"><intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter></activity>
        <receiver android:name="@.Main$Post" android:exported="true" /><service android:name="@.Main$Work" android:exported="true" android:foregroundServiceType="specialUse" />""", ("POST_NOTIFICATIONS", "CAMERA", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_SPECIAL_USE"))
