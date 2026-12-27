package trial;

import android.app.AppOpsManager;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.UserManager;
import android.provider.Settings;
import java.io.FileWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** One command per broadcast from the shell; the answer is the result of the broadcast. */
public class Commands extends BroadcastReceiver {
    private static final String WSS = "android.permission.WRITE_SECURE_SETTINGS";
    private static final String MEDIA = "android:project_media";

    @Override public void onReceive(Context context, Intent intent) {
        PendingResult pending = goAsync();
        Context app = context.getApplicationContext();
        new Thread(() -> {
            String answer;
            try { answer = run(app, intent); } catch (Throwable e) { answer = "threw " + e; }
            pending.setResult(1, answer, null);
            pending.finish();
        }).start();
    }

    private String run(Context c, Intent intent) throws Exception {
        DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
        ComponentName me = new ComponentName(c, Admin.class);
        String what = intent.getStringExtra("do");
        int port = intent.getIntExtra("port", 0);
        switch (what) {
            case "state": return state(c);
            case "global":
                dpm.setGlobalSetting(me, intent.getStringExtra("name"), intent.getStringExtra("value"));
                return state(c);
            case "grant":
                return "setPermissionGrantState=" + dpm.setPermissionGrantState(me, c.getPackageName(), WSS,
                    DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED) + " " + state(c);
            case "secure": // what the rights are for
                Settings.Secure.putString(c.getContentResolver(), "enabled_accessibility_services",
                    new ComponentName(c, Access.class).flattenToString());
                return state(c);
            case "appop":
                AppOpsManager.class.getMethod("setMode", String.class, int.class, String.class, int.class)
                    .invoke(c.getSystemService(AppOpsManager.class), intent.getStringExtra("name"),
                        c.getApplicationInfo().uid, c.getPackageName(), intent.getIntExtra("mode", 0));
                return state(c);
            case "files": {
                java.io.File file = new java.io.File("/sdcard/Download/" + intent.getStringExtra("name"));
                return "exists=" + file.exists() + " deleted=" + file.delete();
            }
            case "serial": { // step by step, so that a killed process shows
                String step = intent.getStringExtra("step");
                String right = "android.permission.READ_PHONE_STATE", me_ = c.getPackageName();
                String done = "";
                if (step.equals("grant")) done = "set=" + dpm.setPermissionGrantState(me, me_, right, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED);
                if (step.equals("default")) done = "set=" + dpm.setPermissionGrantState(me, me_, right, DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT);
                if (step.equals("deny")) done = "set=" + dpm.setPermissionGrantState(me, me_, right, DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED);
                if (step.equals("onkill")) c.getClass().getMethod("revokeSelfPermissionOnKill", String.class).invoke(c, right);
                String serial;
                try { serial = android.os.Build.getSerial().equals(intent.getStringExtra("name")) ? "same as adb" : "another"; }
                catch (SecurityException e) { serial = "refused"; }
                return done + " granted=" + (c.checkSelfPermission(right) == 0) + " policy=" + dpm.getPermissionGrantState(me, me_, right)
                    + " serial=" + serial + " pid=" + android.os.Process.myPid();
            }
            case "suspend": {
                String[] settings = {"com.android.settings"};
                String[] failed = dpm.setPackagesSuspended(me, settings, true);
                dpm.setPackagesSuspended(me, settings, false);
                return "could not suspend: " + java.util.Arrays.toString(failed);
            }
            case "font": // text size, a setting of its own app-op
                Settings.System.putFloat(c.getContentResolver(), Settings.System.FONT_SCALE, 1.3f);
                return "may write=" + Settings.System.canWrite(c) + " font="
                    + Settings.System.getFloat(c.getContentResolver(), Settings.System.FONT_SCALE, 1f);
            case "capture": return Capture.result;
            case "find": return find(c, intent.getStringExtra("type"));
            case "connect": return "loopback=" + open(port);
            case "pictures": return Access.pictures(5000);
            case "lock": return lock(c, dpm, me, port);
            case "log":
                return new String(java.nio.file.Files.readAllBytes(new java.io.File(c.getFilesDir(), "log").toPath()));
            default: return "unknown";
        }
    }

    private static String state(Context c) throws Exception {
        String port = (String) Class.forName("android.os.SystemProperties").getMethod("get", String.class)
            .invoke(null, "service.adb.tls.port");
        int op = c.getSystemService(AppOpsManager.class)
            .unsafeCheckOpNoThrow(MEDIA, c.getApplicationInfo().uid, c.getPackageName());
        return "adb=" + global(c, "adb_enabled") + " wifi=" + global(c, "adb_wifi_enabled") + " dev="
            + global(c, "development_settings_enabled") + " port=" + port + " secure_settings="
            + (c.checkSelfPermission(WSS) == 0) + " project_media=" + (op == 0) + " files="
            + android.os.Environment.isExternalStorageManager() + " access=" + (Access.current != null);
    }

    private static String global(Context c, String name) { return Settings.Global.getString(c.getContentResolver(), name); }

    private static boolean open(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 1000);
            return true;
        } catch (Exception e) { return false; }
    }

    /** Forbids debugging as Guppy does, looks for seven seconds from inside, then opens it again for the test. */
    private static String lock(Context c, DevicePolicyManager dpm, ComponentName me, int port) throws Exception {
        try (FileWriter log = new FileWriter(new java.io.File(c.getFilesDir(), "log"))) {
            log.write("before open=" + open(port) + " " + state(c) + "\n");
            long start = System.currentTimeMillis();
            dpm.addUserRestriction(me, UserManager.DISALLOW_DEBUGGING_FEATURES);
            for (int i = 0; i < 7; i++) {
                log.write((System.currentTimeMillis() - start) + " ms open=" + open(port) + " " + state(c) + "\n");
                log.flush();
                Thread.sleep(1000);
            }
            dpm.setGlobalSetting(me, "adb_wifi_enabled", "1");
            Thread.sleep(500);
            log.write("asked again while forbidden: " + state(c) + "\n");
        } finally {
            dpm.clearUserRestriction(me, UserManager.DISALLOW_DEBUGGING_FEATURES);
            dpm.setGlobalSetting(me, "adb_enabled", "1");
        }
        return "done";
    }

    private static String find(Context c, String type) throws Exception {
        NsdManager nsd = c.getSystemService(NsdManager.class);
        CountDownLatch done = new CountDownLatch(1);
        StringBuffer found = new StringBuffer();
        NsdManager.DiscoveryListener listener = new NsdManager.DiscoveryListener() {
            @Override public void onStartDiscoveryFailed(String t, int e) { found.append("failed ").append(e); done.countDown(); }
            @Override public void onStopDiscoveryFailed(String t, int e) { }
            @Override public void onDiscoveryStarted(String t) { }
            @Override public void onDiscoveryStopped(String t) { }
            @Override public void onServiceLost(NsdServiceInfo i) { }
            @Override public void onServiceFound(NsdServiceInfo info) {
                nsd.resolveService(info, new NsdManager.ResolveListener() {
                    @Override public void onResolveFailed(NsdServiceInfo i, int e) { found.append("unresolved ").append(e); done.countDown(); }
                    @Override public void onServiceResolved(NsdServiceInfo i) { found.append("port=").append(i.getPort()); done.countDown(); }
                });
            }
        };
        nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener);
        done.await(7, TimeUnit.SECONDS);
        nsd.stopServiceDiscovery(listener);
        return "found " + found;
    }
}
