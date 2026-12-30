package de.parkkino;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.IBinder;

/** Vordergrund-Dienst mit Medien-Benachrichtigung, damit der Ton im Hintergrund weiterläuft. */
public class PlaybackService extends Service {

    static final String ACTION_SHOW = "show", ACTION_TOGGLE = "toggle",
            ACTION_NEXT = "next", ACTION_PREV = "prev";
    private static final String CHANNEL = "playback";
    private static final int ID = 21;   // eigene Nummer (7 = Spiegeln)

    static void show(Context ctx, String title, boolean playing) {
        Intent i = new Intent(ctx, PlaybackService.class).setAction(ACTION_SHOW)
                .putExtra("title", title).putExtra("playing", playing);
        try {
            // Bewusst startService: startForegroundService würde die App beenden, falls Android
            // den Vordergrund-Start danach verweigert. So ist der schlimmste Fall: keine Benachrichtigung.
            ctx.startService(i);
        } catch (Exception ignored) {
            // Android erlaubt den Start gerade nicht (App im Hintergrund) – Ton läuft trotzdem weiter
        }
    }

    static void hide(Context ctx) {
        try {
            ctx.stopService(new Intent(ctx, PlaybackService.class));
        } catch (Exception ignored) { }
        ctx.getSystemService(NotificationManager.class).cancel(ID);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent != null ? intent.getAction() : null;
        if (ACTION_TOGGLE.equals(a)) Playback.get(this).toggle();
        else if (ACTION_NEXT.equals(a)) Playback.get(this).next();
        else if (ACTION_PREV.equals(a)) Playback.get(this).prev();
        else if (ACTION_SHOW.equals(a)) {
            boolean playing = intent.getBooleanExtra("playing", false);
            Notification n = build(intent.getStringExtra("title"), playing);
            if (playing) {
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
                    } else {
                        startForeground(ID, n);
                    }
                } catch (Exception e) {
                    getSystemService(NotificationManager.class).notify(ID, n);
                }
            } else {
                stopForeground(STOP_FOREGROUND_DETACH);
                getSystemService(NotificationManager.class).notify(ID, n);
            }
        }
        return START_NOT_STICKY;
    }

    private Notification build(String title, boolean playing) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Wiedergabe",
                    NotificationManager.IMPORTANCE_LOW));
        }
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_play)
                .setContentTitle(title)
                .setContentText("Park-Kino")
                .setContentIntent(open)
                .setOngoing(playing)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(action(R.drawable.ic_rewind, "Zurück", ACTION_PREV, 1))
                .addAction(action(playing ? R.drawable.ic_pause : R.drawable.ic_play,
                        playing ? "Pause" : "Weiter", ACTION_TOGGLE, 2))
                .addAction(action(R.drawable.ic_forward, "Vor", ACTION_NEXT, 3))
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(Playback.get(this).token())
                        .setShowActionsInCompactView(0, 1, 2))
                .build();
    }

    private Notification.Action action(int icon, String label, String act, int req) {
        PendingIntent pi = PendingIntent.getService(this, req,
                new Intent(this, PlaybackService.class).setAction(act), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(Icon.createWithResource(this, icon), label, pi).build();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
