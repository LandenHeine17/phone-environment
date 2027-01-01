package dev.landen.pretend;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.provider.Settings;
import android.speech.RecognitionService;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;
import java.util.ArrayList;
import java.util.Arrays;

/** settings put global pretend_ears good|empty|nomatch|mute|hang|silent, then tap a mic. */
public class Ears extends RecognitionService {
    private final Handler main = new Handler(Looper.getMainLooper());

    private interface Step { void run() throws RemoteException; }

    private void at(long ms, Step s) {
        main.postDelayed(() -> { try { s.run(); } catch (RemoteException e) { Log.w("PretendEars", "gone"); } }, ms);
    }

    private static Bundle words(String... w) {
        Bundle b = new Bundle();
        b.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, new ArrayList<>(Arrays.asList(w)));
        return b;
    }

    @Override protected void onStartListening(Intent intent, Callback c) {
        String how = Settings.Global.getString(getContentResolver(), "pretend_ears");
        Log.i("PretendEars", "start " + how + " in " + intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE));
        if (how == null || how.equals("mute")) return;
        at(200, () -> c.readyForSpeech(new Bundle()));
        if (how.equals("silent")) { at(2500, () -> c.error(SpeechRecognizer.ERROR_NO_MATCH)); return; }
        at(500, c::beginningOfSpeech);
        for (int i = 0; i < 20; i++) at(500 + i * 100, () -> c.rmsChanged(7f));
        at(1000, () -> c.partialResults(words("the button")));
        at(1800, () -> c.partialResults(words("the button is too small")));
        if (how.equals("hang")) return;
        at(3000, c::endOfSpeech);
        switch (how) {
            case "empty": at(3200, () -> c.results(words())); break;
            case "nomatch": at(3200, () -> c.error(SpeechRecognizer.ERROR_NO_MATCH)); break;
            default: at(3200, () -> c.results(words("The button is too small")));
        }
    }

    @Override protected void onStopListening(Callback c) { Log.i("PretendEars", "stop"); }
    @Override protected void onCancel(Callback c) { main.removeCallbacksAndMessages(null); Log.i("PretendEars", "cancel"); }
}
