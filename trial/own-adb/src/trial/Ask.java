package trial;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;

/** Asks for the screen as any app does. With the app-op Android answers without a question. */
public class Ask extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Capture.result = "asked, no answer";
        startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(), 1);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        Capture.result = "answer " + result;
        if (result == RESULT_OK) startForegroundService(new Intent(this, Capture.class).putExtra("data", data));
        finish();
    }
}
