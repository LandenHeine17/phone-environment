package standin;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.util.Log;
import java.util.ArrayList;
import java.util.List;

/** A pretend player: a session with a song, a queue and a like button. "queue" false leaves the queue out. */
public class Player extends Activity {
    static MediaSession session;
    static final String[] SONGS = {"Paper Lanterns", "Slow Morning", "Prairie Lights", "Ten Below", "Gravel Road", "Night Bus", "Quiet Hours"};
    static int at = 0;
    static boolean playing = true;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (session == null) session = new MediaSession(getApplicationContext(), "stand-in");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { playing = true; tell("play", 61000); }
            @Override public void onPause() { playing = false; tell("pause", 61000); }
            @Override public void onSkipToNext() { at++; tell("next", 0); }
            @Override public void onSkipToPrevious() { at--; tell("previous", 0); }
            @Override public void onSeekTo(long ms) { tell("seek " + ms, ms); }
            @Override public void onSkipToQueueItem(long id) { at = (int) id - 1; tell("jump " + id, 0); }
            @Override public void onCustomAction(String a, Bundle x) { tell("pressed " + a, 61000); }
        });
        at = 0;
        playing = true;
        if (getIntent().getBooleanExtra("queue", true)) {
            List<MediaSession.QueueItem> q = new ArrayList<>();
            for (int i = 0; i < SONGS.length; i++)
                q.add(new MediaSession.QueueItem(new MediaDescription.Builder().setMediaId("" + i).setTitle(SONGS[i]).setSubtitle("The Stand-ins").build(), i + 1));
            session.setQueue(q);
        } else session.setQueue(null);
        tell("start", 61000);
        session.setActive(true);
        finish();
    }

    static void tell(String what, long position) {
        Log.i("StandIn", "player: " + what);
        Bitmap art = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888);
        Paint p = new Paint();
        p.setShader(new LinearGradient(0, 0, 640, 640, 0xFF3F51B5, 0xFFFF7043, Shader.TileMode.CLAMP));
        new Canvas(art).drawPaint(p);
        session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, SONGS[at]).putString(MediaMetadata.METADATA_KEY_ARTIST, "The Stand-ins")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, 201000).putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art).build());
        long can = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
            | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM;
        session.setPlaybackState(new PlaybackState.Builder().setActions(can).setActiveQueueItemId(at + 1)
            .addCustomAction("like", "Like", com.google.android.keep.R.drawable.heart)
            .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, position, 1f).build());
    }
}
