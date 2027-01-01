package standin;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

/** Shows what was shared to it, or with "--ez clip true" what was copied, and writes it to the log for the test. */
public class Notes extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!getIntent().getBooleanExtra("clip", false)) got(getIntent().getStringExtra(Intent.EXTRA_TEXT));
    }

    /** Android only lets the app in front read what was copied. */
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused || !getIntent().getBooleanExtra("clip", false)) return;
        ClipData clip = getSystemService(ClipboardManager.class).getPrimaryClip();
        got(clip == null ? null : String.valueOf(clip.getItemAt(0).getText()));
    }

    private void got(String text) {
        Log.i("StandIn", "note: " + text);
        // All of it: a line in the log is cut off at 4,000 letters.
        try (java.io.FileOutputStream f = openFileOutput("got.txt", 0)) { f.write(String.valueOf(text).getBytes("UTF-8")); } catch (java.io.IOException e) { Log.w("StandIn", e); }
        TextView v = new TextView(this);
        v.setPadding(60, 300, 60, 60);
        v.setTextSize(22);
        v.setText("Stand-in for Keep got:\n" + text);
        setContentView(v);
    }
}
