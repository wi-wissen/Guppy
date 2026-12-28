"""The owner of the device records the screen: only rights it can take itself."""
import apps
from apps import OWNER

MORE = r"""
  static volatile String seen = "not asked";
  static void watch(View t, WindowManager m) { if (Build.VERSION.SDK_INT < 35 || t.getDisplay() == null && t.getWindowToken() == null) return; m.registerTrustedPresentationListener(t.getWindowToken(), new android.window.TrustedPresentationThresholds(0.9f, 0.9f, 100), Runnable::run, is -> { seen = "" + is; say("pill presented " + is); }); }
  static volatile int frames, marked, unmarked, colour; static volatile boolean on; static volatile long asked, first; static volatile String note = "";
  static long Process_cpu() { return android.os.Process.getElapsedCpuTime(); }
  static void record(Context c) { frames = marked = unmarked = 0; first = 0; note = ""; asked = SystemClock.elapsedRealtime();
    c.startActivity(new Intent(c, Ask.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)); }
  static String state() { return "recording " + on + ", first picture after " + (first == 0 ? "never" : (first - asked) + " ms") + ", pictures " + frames + ", with pill " + marked + ", without " + unmarked + ", colour " + Integer.toHexString(colour) + ", Android says the pill is seen: " + seen + " " + note; }
  public static class Ask extends Activity {
    protected void onCreate(Bundle b) { super.onCreate(b); if (b == null) startActivityForResult(getSystemService(android.media.projection.MediaProjectionManager.class).createScreenCaptureIntent(), 3); }
    protected void onActivityResult(int r, int code, Intent data) { say("answer " + code); if (code == RESULT_OK) startForegroundService(new Intent(this, Cap.class).putExtra("code", code).putExtra("data", data)); else note = "refused " + code; finish(); }
  }
  public static class Cap extends Service {
    static android.media.projection.MediaProjection now; HandlerThread t; android.media.ImageReader reader;
    public IBinder onBind(Intent i) { return null; }
    public int onStartCommand(Intent i, int f, int id) { try {
      getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("r", "Recording", 2));
      startForeground(4, new Notification.Builder(this, "r").setSmallIcon(android.R.drawable.ic_menu_view).setContentTitle("Somebody looks at this screen").build(), 32);
      now = getSystemService(android.media.projection.MediaProjectionManager.class).getMediaProjection(i.getIntExtra("code", 0), i.getParcelableExtra("data"));
      t = new HandlerThread("cap"); t.start(); Handler h = new Handler(t.getLooper());
      now.registerCallback(new android.media.projection.MediaProjection.Callback() { public void onStop() { on = false; note += " stopped by Android or the app"; say("recording stopped"); stopSelf(); } }, h);
      Point p = new Point(); getSystemService(DisplayManager.class).getDisplay(0).getRealSize(p);
      reader = android.media.ImageReader.newInstance(p.x, p.y, PixelFormat.RGBA_8888, 3);
      reader.setOnImageAvailableListener(r -> { try (android.media.Image m = r.acquireLatestImage()) { if (m == null) return; android.media.Image.Plane e = m.getPlanes()[0]; java.nio.ByteBuffer d = e.getBuffer();
        if (frames++ == 0) first = SystemClock.elapsedRealtime(); int[] c = at(d, e, p.x / 2 - 150, 300); boolean there = c[0] > 200 && c[1] < 100 && c[2] > 200; if (there) marked++; else unmarked++;
        int[] k = at(d, e, p.x / 2, p.y * 3 / 4); colour = (k[0] << 16) | (k[1] << 8) | k[2]; } }, h);
      now.createVirtualDisplay("rec", p.x, p.y, 240, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, h); on = true;
      } catch (Exception e) { note = "ERROR " + e; say(note); stopSelf(); } return START_NOT_STICKY; }
    static int[] at(java.nio.ByteBuffer d, android.media.Image.Plane e, int x, int y) { int o = y * e.getRowStride() + x * e.getPixelStride(); return new int[]{d.get(o) & 255, d.get(o + 1) & 255, d.get(o + 2) & 255}; }
  }
  public static class Early extends Activity { protected void onCreate(Bundle b) { super.onCreate(b); say("early page"); TextView t = new TextView(this); t.setText("Starting"); t.setTextSize(40); t.setPadding(200, 300, 0, 0); setContentView(t); } }
  static volatile long pushed, seenAt; static volatile String seenWhat = ""; static final List<String> log = Collections.synchronizedList(new ArrayList<>());
  /** Sees which page came to the front, and puts the start screen above those of the settings. */
  public static class Guard {
    static HandlerThread t; static Handler h; static volatile int every; static long from; static int rounds;
    static void set(Context c, int ms) { every = ms; if (t == null) { t = new HandlerThread("guard", -8); t.start(); h = new Handler(t.getLooper()); } h.removeCallbacksAndMessages(null); from = System.currentTimeMillis(); every = ms == 1 ? 0 : ms; wire(c, ms == 1); if (every > 0) h.post(() -> look(c)); }
    static boolean away(String p, String k) { if (p == null || k == null) return false; if (p.equals("com.android.settings")) return !k.contains("ActionDisabledByAdmin") && !k.contains("FallbackHome");
      return p.endsWith("permissioncontroller") && !k.contains("GrantPermissions") && (k.contains("role.ui") || k.contains("safetycenter") || k.contains("ManagePermissions")); }
    static View wire; static int fired;
    /** A window nobody sees. Android hides it above its own pages, and says so: only then somebody has to look. */
    static void wire(Context c, boolean on) { new Handler(Looper.getMainLooper()).post(() -> { WindowManager m = c.getSystemService(WindowManager.class); if (wire != null) { m.removeView(wire); wire = null; } if (!on) return;
      View v = new View(c); WindowManager.LayoutParams p = new WindowManager.LayoutParams(8, 8, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT); p.gravity = Gravity.BOTTOM | Gravity.START; p.setTitle("WIRE"); m.addView(v, p); wire = v;
      v.postDelayed(() -> { try { m.registerTrustedPresentationListener(v.getWindowToken(), new android.window.TrustedPresentationThresholds(0.5f, 0.5f, 1), Runnable::run, seen -> { if (!seen) { fired++; from = System.currentTimeMillis() - 1500; for (int d : new int[]{0, 30, 80, 160, 320, 640, 1200}) h.postDelayed(() -> look(c), d); } }); say("wire listens"); } catch (Throwable x) { say("wire ERROR " + x); } }, 500); }); }
    static void look(Context c) { rounds++; try {
        long now = System.currentTimeMillis(); android.app.usage.UsageEvents all = c.getSystemService(android.app.usage.UsageStatsManager.class).queryEvents(from - 50, now + 1000); android.app.usage.UsageEvents.Event e = new android.app.usage.UsageEvents.Event(); String p = null, k = null; long at = 0;
        while (all.getNextEvent(e)) if (e.getEventType() == 1) { p = e.getPackageName(); k = e.getClassName(); at = e.getTimeStamp(); }
        if (at > 0) from = at + 51;
        if (away(p, k)) { seenAt = at; seenWhat = k.substring(k.lastIndexOf('.') + 1); pushed = now; c.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)); }
      } catch (Throwable x) { say("guard ERROR " + x); } if (every > 0) h.postDelayed(() -> look(c), every); }
  }
  public static class Tile extends android.service.quicksettings.TileService { public void onStartListening() { android.service.quicksettings.Tile t = getQsTile(); t.setLabel("Internet of the class"); t.setState(2); t.updateTile(); } public void onClick() { say("tile clicked"); } }
  public static class Boot extends BroadcastReceiver { public void onReceive(Context c, Intent i) {
    Context a = c.getApplicationContext(); if (!a.getSharedPreferences("s", 0).getBoolean("auto", false)) return;
    say("boot"); int g = a.getSharedPreferences("s", 0).getInt("guard", 0); if (g > 0) { Guard.set(a, g); say("guard after boot " + g); return; } pin = true; if (now != null) now.follow();
    try { say("pill after boot " + new Do().act(a, "pill", "", 1)); } catch (Throwable e) { say("pill after boot ERROR " + e); }
    new Handler(Looper.getMainLooper()).postDelayed(() -> { say("recording after boot"); record(a); }, 45000); } }
"""
CASES = r"""
        case "locks": NotificationManager nm = c.getSystemService(NotificationManager.class); for (int k = 0; k < 12; k++) nm.cancel(100 + k);
          nm.createNotificationChannel(new NotificationChannel("locks", "Locks", 2)); int[] icons = {android.R.drawable.ic_lock_lock, android.R.drawable.ic_menu_search, android.R.drawable.ic_menu_camera, android.R.drawable.ic_menu_call, android.R.drawable.ic_menu_mapmode, android.R.drawable.ic_lock_silent_mode, android.R.drawable.ic_menu_view, android.R.drawable.ic_delete};
          for (int k = 0; k < n; k++) { Notification.Builder b = new Notification.Builder(c, "locks").setSmallIcon(icons[k]).setContentTitle("Lock " + k).setContentText("Closed by the teacher").setOngoing(true).setShowWhen(false); if (arg.equals("own")) b.setGroup("lock" + k); nm.notify(100 + k, b.build()); }
          return "posted " + n;
        case "wifi": return "asked " + c.getSystemService(android.net.wifi.WifiManager.class).setWifiEnabled(n == 1);
        case "blue": android.bluetooth.BluetoothAdapter blue = c.getSystemService(android.bluetooth.BluetoothManager.class).getAdapter(); return "asked " + (n == 1 ? blue.enable() : blue.disable());
        case "data": c.getSystemService(android.telephony.TelephonyManager.class).setDataEnabled(n == 1); return "asked";
        case "guard": Guard.set(c, n); c.getSharedPreferences("s", 0).edit().putInt("guard", n).commit(); return "every " + n;
        case "pushes": String all = String.join(";", log); log.clear(); return all;
        case "cost": return Process_cpu() + "," + (Guard.rounds + 1000 * Guard.fired) + "," + SystemClock.elapsedRealtime();
        case "usage": android.app.usage.UsageEvents u = c.getSystemService(android.app.usage.UsageStatsManager.class).queryEvents(System.currentTimeMillis() - 60000, System.currentTimeMillis()); return "may read " + u.hasNextEvent();
        case "tiles": return "" + android.provider.Settings.Secure.putString(c.getContentResolver(), "sysui_qs_tiles", arg);
        case "hide": return "hidden asked " + d.setApplicationHidden(a, arg, n == 1) + ", is " + d.isApplicationHidden(a, arg);
        case "own": Object ops = c.getSystemService(AppOpsManager.class); for (String o : arg.split(",")) AppOpsManager.class.getMethod("setMode", String.class, int.class, String.class, int.class).invoke(ops, o, android.os.Process.myUid(), c.getPackageName(), n);
          return "may draw " + android.provider.Settings.canDrawOverlays(c) + ", project_media " + c.getSystemService(AppOpsManager.class).unsafeCheckOpNoThrow("android:project_media", android.os.Process.myUid(), c.getPackageName());
        case "later": new Handler(Looper.getMainLooper()).postDelayed(() -> record(c), n * 1000L); return "ok";
        case "state": return state();
        case "stop": if (Cap.now != null) Cap.now.stop(); return "ok";
        case "auto": c.getSharedPreferences("s", 0).edit().putBoolean("auto", n == 1).commit(); return "ok";
"""


def owner(early=False):
    code = apps.OWNER_CODE.replace("super.onResume(); now = this; follow();", "super.onResume(); now = this; follow(); if (pushed > 0) { log.add(seenWhat + \":\" + (pushed - seenAt) + \":\" + (System.currentTimeMillis() - seenAt)); pushed = 0; }", 1).replace("m.addView(t, p);", "m.addView(t, p); if (s.getDisplayId() == 0) t.postDelayed(() -> watch(t, m), 500);", 1).replace("  public static class Admin extends", MORE + "  public static class Admin extends", 1).replace("      switch (what) {", "      switch (what) {" + CASES, 1)
    inside = """<activity android:name="@.Main" android:exported="true" android:launchMode="singleTask" android:label="Owner"><intent-filter><action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.HOME" /><category android:name="android.intent.category.DEFAULT" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter></activity>
        <activity android:name="@.Main$Ask" android:theme="@android:style/Theme.Translucent.NoTitleBar" android:taskAffinity="org.example.ask" android:excludeFromRecents="true" android:exported="false" />
        <service android:name="@.Main$Cap" android:exported="false" android:foregroundServiceType="mediaProjection" />
        <service android:name="@.Main$Tile" android:exported="true" android:label="Internet of the class" android:icon="@android:drawable/ic_lock_lock" android:permission="android.permission.BIND_QUICK_SETTINGS_TILE"><intent-filter><action android:name="android.service.quicksettings.action.QS_TILE" /></intent-filter></service>
        <receiver android:name="@.Main$Boot" android:exported="true"><intent-filter><action android:name="android.intent.action.BOOT_COMPLETED" /></intent-filter></receiver>
        <receiver android:name="@.Main$Do" android:exported="true" /><receiver android:name="@.Main$Admin" android:exported="true" android:permission="android.permission.BIND_DEVICE_ADMIN">
        <meta-data android:name="android.app.device_admin" android:resource="@xml/admin" /><intent-filter><action android:name="android.app.action.DEVICE_ADMIN_ENABLED" /></intent-filter></receiver>"""
    if early:  # also before the tablet is unlocked for the first time
        inside = """<activity android:name="@.Main$Early" android:exported="true" android:directBootAware="true" android:excludeFromRecents="true"><intent-filter><action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.HOME" /><category android:name="android.intent.category.DEFAULT" /></intent-filter></activity>""" + inside
    return apps.build(OWNER, code, inside.replace("@xml", "\0xml").replace("@android", "\0android"),
        ("SYSTEM_ALERT_WINDOW", "QUERY_ALL_PACKAGES", "POST_NOTIFICATIONS", "RECEIVE_BOOT_COMPLETED", "WRITE_SECURE_SETTINGS", "PACKAGE_USAGE_STATS", "CHANGE_WIFI_STATE", "ACCESS_WIFI_STATE", "BLUETOOTH", "BLUETOOTH_ADMIN", "BLUETOOTH_CONNECT", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MEDIA_PROJECTION"))
