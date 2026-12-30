package de.parkkino;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Parkuhr: erinnert 10 Minuten vor Ablauf der Parkzeit und beim Ablauf –
 * per Benachrichtigung am Handy (auch ohne Auto) und als Hinweis im Auto.
 */
public class ParkTimer extends BroadcastReceiver {

    static final String ACTION_WARN = "de.parkkino.PARK_WARN";
    static final String ACTION_END = "de.parkkino.PARK_END";
    static final String ACTION_CANCEL = "de.parkkino.PARK_CANCEL";
    static final int WARN_MIN = 10;
    /** So lange bleibt "abgelaufen" sichtbar (Handy und Auto), danach ist die Parkuhr aus. */
    static final long EXPIRED_SHOW_MS = 30 * 60_000L;
    private static final String CHANNEL = "parkuhr", CHANNEL_RUN = "parkuhr_lauf";
    private static final int NOTE_ID = 31;

    /** Stellt die Parkuhr auf jetzt + minutes; 0 = aus. */
    static void set(Context ctx, int minutes) {
        Prefs p = new Prefs(ctx);
        cancelAlarms(ctx);
        if (minutes <= 0) {
            p.parkEnd(0);
            nm(ctx).cancel(NOTE_ID);
            return;
        }
        long end = System.currentTimeMillis() + minutes * 60_000L;
        p.parkEnd(end);
        scheduleAlarms(ctx, end);
        showRunning(ctx, end);
    }

    /** Restzeit in ms: > 0 läuft, 0 = keine Parkuhr, < 0 = abgelaufen. */
    static long left(Context ctx) {
        Prefs p = new Prefs(ctx);
        long end = p.parkEnd();
        if (end == 0) return 0;
        long l = end - System.currentTimeMillis();
        if (l < -EXPIRED_SHOW_MS) {               // lange abgelaufen: Parkuhr ist aus
            p.parkEnd(0);
            return 0;
        }
        return l == 0 ? -1 : l;
    }

    /** "noch 42 Min." / "abgelaufen" / null (aus). */
    static String text(Context ctx) {
        long l = left(ctx);
        if (l == 0) return null;
        if (l < 0) return "abgelaufen";
        long min = (l + 59_999) / 60_000;
        if (min < 60) return "noch " + min + " Min.";
        return String.format(java.util.Locale.GERMANY, "noch %d:%02d Std.", min / 60, min % 60);
    }

    private static void scheduleAlarms(Context ctx, long end) {
        long now = System.currentTimeMillis();
        long warn = end - WARN_MIN * 60_000L;
        if (warn > now + 30_000) alarm(ctx, warn, ACTION_WARN, 1);
        alarm(ctx, end, ACTION_END, 2);
    }

    private static PendingIntent pi(Context ctx, String action, int req) {
        return PendingIntent.getBroadcast(ctx, req, new Intent(ctx, ParkTimer.class).setAction(action),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static void alarm(Context ctx, long at, String action, int req) {
        AlarmManager am = ctx.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent pi = pi(ctx, action, req);
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (Exception e) {     // exakter Wecker verweigert → ungefähr reicht auch
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); } catch (Exception ignored) { }
        }
    }

    private static void cancelAlarms(Context ctx) {
        AlarmManager am = ctx.getSystemService(AlarmManager.class);
        if (am == null) return;
        am.cancel(pi(ctx, ACTION_WARN, 1));
        am.cancel(pi(ctx, ACTION_END, 2));
    }

    private static NotificationManager nm(Context ctx) {
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel c = new NotificationChannel(CHANNEL, "Parkuhr-Erinnerung",
                    NotificationManager.IMPORTANCE_HIGH);
            c.setDescription("10 Minuten vor Ablauf und bei Ablauf der Parkzeit");
            nm.createNotificationChannel(c);
        }
        if (nm.getNotificationChannel(CHANNEL_RUN) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL_RUN, "Parkuhr läuft",
                    NotificationManager.IMPORTANCE_LOW));
        }
        return nm;
    }

    private static PendingIntent openApp(Context ctx) {
        return PendingIntent.getActivity(ctx, 3, new Intent(ctx, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    }

    private static Notification.Action cancelAction(Context ctx) {
        return new Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(ctx, R.drawable.ic_close),
                "Parkuhr aus", pi(ctx, ACTION_CANCEL, 4)).build();
    }

    /** Laufende Parkuhr mit Countdown in der Benachrichtigung. */
    private static void showRunning(Context ctx, long end) {
        try {
            nm(ctx).notify(NOTE_ID, new Notification.Builder(ctx, CHANNEL_RUN)
                    .setSmallIcon(R.drawable.ic_timer)
                    .setContentTitle("Parkuhr läuft")
                    .setContentText("Erinnerung " + WARN_MIN + " Min. vor Ablauf")
                    .setWhen(end)
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setContentIntent(openApp(ctx))
                    .addAction(cancelAction(ctx))
                    .build());
        } catch (Exception ignored) { }
    }

    private static void alert(Context ctx, String title, String text, boolean done) {
        try {
            Notification.Builder b = new Notification.Builder(ctx, CHANNEL)
                    .setSmallIcon(R.drawable.ic_timer)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setCategory(Notification.CATEGORY_REMINDER)
                    .setAutoCancel(true)
                    .setContentIntent(openApp(ctx));
            if (!done) b.addAction(cancelAction(ctx));
            nm(ctx).notify(NOTE_ID, b.build());
        } catch (Exception ignored) { }
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        String a = intent.getAction();
        Prefs p = new Prefs(ctx);
        long end = p.parkEnd();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a) || "android.intent.action.MY_PACKAGE_REPLACED".equals(a)) {
            // Wecker überleben keinen Neustart / kein Update → neu stellen
            if (end > System.currentTimeMillis()) {
                scheduleAlarms(ctx, end);
                showRunning(ctx, end);
            }
            return;
        }
        if (ACTION_CANCEL.equals(a)) {
            set(ctx, 0);
            return;
        }
        if (end == 0) return;                      // inzwischen ausgeschaltet
        if (ACTION_WARN.equals(a)) {
            alert(ctx, "Parkzeit endet in " + WARN_MIN + " Minuten", "Zeit, zum Auto zu gehen", false);
        } else if (ACTION_END.equals(a)) {
            // parkEnd bleibt: Auto und Handy zeigen noch eine Weile "abgelaufen"
            alert(ctx, "Parkzeit abgelaufen", "Die eingestellte Parkzeit ist um", true);
        }
    }
}
