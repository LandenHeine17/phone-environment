package standin;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

/** Shows what was shared to it and writes it to the log for the test. */
public class Notes extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String text = getIntent().getStringExtra(Intent.EXTRA_TEXT);
        Log.i("StandIn", "note: " + text);
        TextView v = new TextView(this);
        v.setPadding(60, 300, 60, 60);
        v.setTextSize(22);
        v.setText("Stand-in for Keep got:\n" + text);
        setContentView(v);
    }
}
