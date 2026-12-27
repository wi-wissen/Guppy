package org.example.list;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

/** What an entry of the list opens. */
public class EntryPage extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        text.setText("The page of an entry");
        setContentView(text);
    }
}
