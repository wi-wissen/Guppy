package trial;

import android.app.*;
import android.app.admin.DevicePolicyManager;
import android.content.*;
import android.graphics.PixelFormat;
import android.media.*;
import android.media.session.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;

/** One command each, the answer is the result of the broadcast. */
public class Commands extends BroadcastReceiver {
    static View overlay;
    static AudioFocusRequest focus;

    @Override public void onReceive(Context c, Intent i) {
        String answer;
        try { answer = run(c, i); } catch (Throwable e) { answer = e.getClass().getSimpleName() + ": " + e.getMessage(); }
        setResult(1, answer, null);
    }

    private String run(Context context, Intent i) throws Exception {
        Context c = context.getApplicationContext();
        DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
        ComponentName me = new ComponentName(c, Admin.class);
        AudioManager audio = c.getSystemService(AudioManager.class);
        NotificationManager notes = c.getSystemService(NotificationManager.class);
        AppOpsManager ops = c.getSystemService(AppOpsManager.class);
        switch (i.getStringExtra("do")) {
            case "op": {
                String op = i.getStringExtra("op");
                AppOpsManager.class.getMethod("setMode", String.class, int.class, String.class, int.class)
                    .invoke(ops, op, android.os.Process.myUid(), c.getPackageName(), AppOpsManager.MODE_ALLOWED);
                return "mode " + ops.unsafeCheckOpNoThrow(op, android.os.Process.myUid(), c.getPackageName());
            }
            case "overlay": {
                String before = "may draw " + Settings.canDrawOverlays(c);
                overlay = new View(c);
                overlay.setBackgroundColor(0xffff0000);
                WindowManager.LayoutParams p = new WindowManager.LayoutParams(400, 200, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.OPAQUE);
                p.setTitle("trial-overlay");
                c.getSystemService(WindowManager.class).addView(overlay, p);
                return before + ", added";
            }
            case "overlay_off": c.getSystemService(WindowManager.class).removeView(overlay); return "removed";
            case "dnd": {
                String before = "access " + notes.isNotificationPolicyAccessGranted() + ", filter " + notes.getCurrentInterruptionFilter();
                notes.setInterruptionFilter(i.getIntExtra("filter", NotificationManager.INTERRUPTION_FILTER_NONE));
                Thread.sleep(1500);
                return before + " -> " + notes.getCurrentInterruptionFilter();
            }
            case "key":
                for (int action : new int[] { KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP })
                    audio.dispatchMediaKeyEvent(new KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PAUSE));
                return "sent";
            case "focus":
                focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setOnAudioFocusChangeListener(x -> { }).build();
                return "granted " + audio.requestAudioFocus(focus);
            case "focus_back": return "" + audio.abandonAudioFocusRequest(focus);
            case "mute": dpm.setMasterVolumeMuted(me, i.getBooleanExtra("on", true)); Thread.sleep(500); return "muted " + dpm.isMasterVolumeMuted(me);
            case "sessions": {
                StringBuilder all = new StringBuilder("listener " + (Notices.instance != null) + ": ");
                for (MediaController m : c.getSystemService(MediaSessionManager.class).getActiveSessions(new ComponentName(c, Notices.class))) {
                    all.append(m.getPackageName()).append(' ').append(m.getPlaybackState() == null ? "-" : m.getPlaybackState().getState()).append(' ');
                    if (i.getBooleanExtra("pause", false)) m.getTransportControls().pause();
                }
                return all.toString();
            }
            case "listener": // may the owner allow it for itself, with the call of the settings app?
                NotificationManager.class.getMethod("setNotificationListenerAccessGranted", ComponentName.class, boolean.class)
                    .invoke(notes, new ComponentName(c, Notices.class), true);
                return "granted " + notes.isNotificationListenerAccessGranted(new ComponentName(c, Notices.class));
            case "secure_listener": {
                ContentResolver r = c.getContentResolver();
                String name = "enabled_notification_listeners", own = new ComponentName(c, Notices.class).flattenToString();
                Settings.Secure.putString(r, name, own);
                Thread.sleep(2000);
                return "granted " + notes.isNotificationListenerAccessGranted(new ComponentName(c, Notices.class)) + ", runs " + (Notices.instance != null);
            }
            case "alarm": return "exact " + (Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager.class).canScheduleExactAlarms());
            case "zoom": {
                if (Zoom.instance == null) return "no service";
                android.accessibilityservice.AccessibilityService.MagnificationController m = Zoom.instance.getMagnificationController();
                String said = "";
                if (i.hasExtra("scale")) said += "scale " + m.setScale(i.getFloatExtra("scale", 1f), false) + " ";
                if (i.hasExtra("x")) said += "centre " + m.setCenter(i.getFloatExtra("x", 0), i.getFloatExtra("y", 0), false) + " ";
                Thread.sleep(800);
                return said + "-> " + m.getScale() + " at " + (int) m.getCenterX() + "," + (int) m.getCenterY();
            }
            case "battery": return "exempt " + c.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(c.getPackageName());
        }
        return "?";
    }
}
