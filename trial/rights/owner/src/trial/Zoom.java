package trial;
import android.accessibilityservice.AccessibilityService;
public class Zoom extends AccessibilityService {
    static volatile Zoom instance;
    @Override public void onServiceConnected() { instance = this; }
    @Override public void onDestroy() { instance = null; super.onDestroy(); }
    @Override public void onAccessibilityEvent(android.view.accessibility.AccessibilityEvent e) { }
    @Override public void onInterrupt() { }
}
