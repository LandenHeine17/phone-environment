package dev.landen.pretend;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import java.util.ArrayList;
import java.util.Collections;

/** Stands in for Android's voice box: it always hears the same thing. */
public class Box extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            setResult(RESULT_OK, new Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, new ArrayList<>(Collections.singletonList("Said in the voice box"))));
            finish();
        }, 1500);
    }
}
