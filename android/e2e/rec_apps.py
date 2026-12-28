"""The owner of the device records the screen: only rights it can take itself."""
import apps
from apps import OWNER

MORE = r"""
  static volatile String seen = "not asked";
  static void watch(View t, WindowManager m) { if (Build.VERSION.SDK_INT < 35 || t.getDisplay() == null && t.getWindowToken() == null) return; m.registerTrustedPresentationListener(t.getWindowToken(), new android.window.TrustedPresentationThresholds(0.9f, 0.9f, 100), Runnable::run, is -> { seen = "" + is; say("pill presented " + is); }); }
  static volatile int frames, marked, unmarked, colour; static volatile boolean on; static volatile long asked, first; static volatile String note = "";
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
  public static class Tile extends android.service.quicksettings.TileService { public void onStartListening() { android.service.quicksettings.Tile t = getQsTile(); t.setLabel("Internet of the class"); t.setState(2); t.updateTile(); } public void onClick() { say("tile clicked"); } }
  public static class Boot extends BroadcastReceiver { public void onReceive(Context c, Intent i) {
    Context a = c.getApplicationContext(); if (!a.getSharedPreferences("s", 0).getBoolean("auto", false)) return;
    say("boot"); pin = true; if (now != null) now.follow();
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
    code = apps.OWNER_CODE.replace("m.addView(t, p);", "m.addView(t, p); if (s.getDisplayId() == 0) t.postDelayed(() -> watch(t, m), 500);", 1).replace("  public static class Admin extends", MORE + "  public static class Admin extends", 1).replace("      switch (what) {", "      switch (what) {" + CASES, 1)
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
        ("SYSTEM_ALERT_WINDOW", "QUERY_ALL_PACKAGES", "POST_NOTIFICATIONS", "RECEIVE_BOOT_COMPLETED", "WRITE_SECURE_SETTINGS", "CHANGE_WIFI_STATE", "ACCESS_WIFI_STATE", "BLUETOOTH", "BLUETOOTH_ADMIN", "BLUETOOTH_CONNECT", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MEDIA_PROJECTION"))
