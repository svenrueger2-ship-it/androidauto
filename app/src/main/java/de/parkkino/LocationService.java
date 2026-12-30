package de.parkkino;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Vordergrund-Dienst "Standort", solange Park-Kino im Auto läuft.
 * Ohne ihn liefert Android bei ausgeschaltetem Handy-Display oft keine GPS-Daten an die App.
 */
public class LocationService extends Service {

    private static final String CHANNEL = "fahrerkennung";
    private static final int ID = 51;

    static void start(Context ctx) {
        try {
            // Bewusst startService (siehe PlaybackService): schlimmster Fall = kein Dienst, kein Absturz
            ctx.startService(new Intent(ctx, LocationService.class));
        } catch (Exception ignored) { }
    }

    static void stop(Context ctx) {
        try {
            ctx.stopService(new Intent(ctx, LocationService.class));
        } catch (Exception ignored) { }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Fahrerkennung",
                    NotificationManager.IMPORTANCE_MIN));
        }
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_play)
                .setContentTitle("Park-Kino im Auto")
                .setContentText("Fahrerkennung aktiv")
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .setOngoing(true)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else {
                startForeground(ID, n);
            }
        } catch (Exception e) {
            stopSelf();   // Android erlaubt es gerade nicht – GPS läuft dann ohne Dienst weiter
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
