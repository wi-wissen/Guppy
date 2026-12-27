package org.example.list;

import android.app.ListActivity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;

/** An ordinary list of an ordinary app, for tap.py. Every click on an entry opens one more page. */
public class ListPage extends ListActivity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String[] entries = new String[60];
        for (int at = 0; at < entries.length; at++) entries[at] = "Entry " + (at + 1);
        setListAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, entries));
        getListView().setOnItemClickListener((list, view, at, id) -> startActivity(new Intent(this, EntryPage.class)));
    }
}
