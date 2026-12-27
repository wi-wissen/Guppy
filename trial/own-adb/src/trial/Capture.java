package trial;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.IBinder;

/** Takes the first pictures of the screen and says whether they show anything. */
public class Capture extends Service {
    static volatile String result = "never asked";

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("trial", "Trial", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "trial").setSmallIcon(android.R.drawable.ic_menu_view).build());
        try {
            MediaProjection screen = getSystemService(MediaProjectionManager.class)
                .getMediaProjection(Activity_OK, intent.getParcelableExtra("data"));
            Handler handler = new Handler(getMainLooper());
            screen.registerCallback(new MediaProjection.Callback() { }, handler);
            ImageReader reader = ImageReader.newInstance(480, 300, PixelFormat.RGBA_8888, 2);
            reader.setOnImageAvailableListener(it -> {
                try (Image image = it.acquireLatestImage()) {
                    if (image == null) return;
                    java.util.Set<Integer> colours = new java.util.HashSet<>();
                    java.nio.IntBuffer pixels = image.getPlanes()[0].getBuffer().asIntBuffer();
                    while (pixels.hasRemaining()) colours.add(pixels.get());
                    result = "picture with " + colours.size() + " colours";
                    screen.stop(); // its clock in the status bar keeps the screen from coming to rest
                    stopForeground(true);
                    stopSelf();
                }
            }, handler);
            screen.createVirtualDisplay("trial", 480, 300, 160, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.getSurface(), null, handler);
        } catch (Exception e) { result = "threw " + e; }
        return START_NOT_STICKY;
    }

    private static final int Activity_OK = android.app.Activity.RESULT_OK;
}
