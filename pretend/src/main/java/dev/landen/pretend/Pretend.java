package dev.landen.pretend;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Person;
import android.app.Service;
import android.content.Intent;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/** am start-foreground-service -n PKG/dev.landen.pretend.Pretend --es do service --es title T --es text X */
public class Pretend extends Service {
    private MediaSession session;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("quiet", "Quiet", NotificationManager.IMPORTANCE_LOW));
        String what = intent.getStringExtra("do");
        String title = intent.getStringExtra("title");
        String text = intent.getStringExtra("text");
        int id = intent.getIntExtra("id", 5);
        Notification.Builder b = new Notification.Builder(this, "quiet")
                .setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle(title).setContentText(text)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        switch (what == null ? "" : what) {
            case "service": // Still running, the way VPN and dictation apps do it.
                startForeground(1, b.setOngoing(!intent.getBooleanExtra("loose", false)).build());
                return START_NOT_STICKY;
            case "stop":
                startForeground(1, b.build());
                stopForeground(STOP_FOREGROUND_REMOVE);
                nm.cancelAll();
                stopSelf();
                return START_NOT_STICKY;
            case "directions":
                startForeground(1, b.setOngoing(true).setCategory(Notification.CATEGORY_NAVIGATION).build());
                return START_NOT_STICKY;
            case "chat": // --es title Lunabotics --ez group true --esa lines "Sam: hi","Ana: hello". One chat keeps its id.
                Notification.MessagingStyle chat = new Notification.MessagingStyle(new Person.Builder().setName("Me").build());
                boolean group = intent.getBooleanExtra("group", false);
                if (group) chat.setConversationTitle(title).setGroupConversation(true);
                String[] lines = intent.getStringArrayExtra("lines");
                long at = System.currentTimeMillis() - 1000L * lines.length;
                for (String line : lines) {
                    int cut = line.indexOf(": ");
                    String who = line.substring(0, cut);
                    chat.addMessage(line.substring(cut + 2), at += 1000, who.equals("Me") ? null : new Person.Builder().setName(who).build());
                }
                startForeground(99, new Notification.Builder(this, "quiet").setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("Starting").build());
                nm.notify(title.hashCode(), b.setStyle(chat).setCategory(Notification.CATEGORY_MESSAGE).build());
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
                return START_NOT_STICKY;
            case "music":
                music(b, title, text, true);
                return START_NOT_STICKY;
            default: // An ordinary notification. The service itself has to show something for a moment first.
                startForeground(99, new Notification.Builder(this, "quiet").setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("Starting").build());
                nm.notify(id, b.build());
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
                return START_NOT_STICKY;
        }
    }

    private void music(Notification.Builder b, String title, String artist, boolean playing) {
        if (session == null) {
            session = new MediaSession(this, "pretend");
            session.setCallback(new MediaSession.Callback() {
                @Override public void onPause() { state(false); }
                @Override public void onPlay() { state(true); }
                @Override public void onSkipToNext() { song("Second song", "Pretend band"); }
            });
            session.setActive(true);
        }
        song(title, artist);
        // Real players open first and start playing a moment later, and Android only announces the opening.
        new Handler(Looper.getMainLooper()).postDelayed(() -> state(playing), 1000);
        startForeground(1, b.setOngoing(true).setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken())).build());
    }

    private void song(String title, String artist) {
        session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, artist).build());
    }

    private void state(boolean playing) {
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, 0, 1f).build());
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
