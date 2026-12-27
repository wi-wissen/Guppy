package trial;

import android.accessibilityservice.AccessibilityService;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;

/** Measures how many pictures per second Android gives to an accessibility service. */
public class Access extends AccessibilityService {
    static volatile Access current;

    @Override protected void onServiceConnected() { current = this; }
    @Override public void onDestroy() { current = null; }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }

    /** Asks again as soon as Android lets it, for some seconds. */
    static String pictures(int millis) throws Exception {
        Access service = current;
        if (service == null) return "service is off";
        int[] count = new int[2];
        long end = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < end) {
            java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            service.takeScreenshot(Display.DEFAULT_DISPLAY, Runnable::run, new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult result) {
                    result.getHardwareBuffer().close();
                    count[0]++;
                    done.countDown();
                }
                @Override public void onFailure(int code) { count[1]++; done.countDown(); }
            });
            done.await(2, java.util.concurrent.TimeUnit.SECONDS);
            Thread.sleep(20);
        }
        return count[0] + " pictures in " + millis + " ms, refused " + count[1];
    }
}
