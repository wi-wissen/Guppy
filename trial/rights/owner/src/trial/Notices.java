package trial;
public class Notices extends android.service.notification.NotificationListenerService {
    static volatile Notices instance;
    @Override public void onListenerConnected() { instance = this; }
    @Override public void onListenerDisconnected() { instance = null; }
}
