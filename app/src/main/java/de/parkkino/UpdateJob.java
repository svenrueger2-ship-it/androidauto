package de.parkkino;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

/** Schaut alle paar Stunden nach einer neuen Version und meldet sie per Benachrichtigung. */
public class UpdateJob extends JobService {

    private static final int JOB_ID = 11, NOTE_ID = 12;
    private static final String CHANNEL = "updates";

    static void schedule(Context ctx) {
        JobScheduler js = ctx.getSystemService(JobScheduler.class);
        if (js == null || js.getPendingJob(JOB_ID) != null) return;
        try {
            js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(ctx, UpdateJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(6 * 60 * 60 * 1000L)
                    .setPersisted(true)
                    .build());
        } catch (Exception ignored) { }
    }

    /** Benachrichtigung, falls diese Version noch nicht gemeldet wurde. */
    static void notifyIfNew(Context ctx, UpdateChecker.Info info) {
        if (info == null || info.code <= UpdateChecker.currentCode(ctx)) return;
        Prefs p = new Prefs(ctx);
        if (p.notifiedCode() >= info.code) return;
        p.notifiedCode(info.code);
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Updates",
                    NotificationManager.IMPORTANCE_DEFAULT));
        }
        PendingIntent open = PendingIntent.getActivity(ctx, 1,
                new Intent(ctx, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        try {
            nm.notify(NOTE_ID, new Notification.Builder(ctx, CHANNEL)
                    .setSmallIcon(R.drawable.ic_reload)
                    .setContentTitle("Park-Kino " + info.name + " ist da")
                    .setContentText(info.notes.isEmpty() ? "Antippen zum Aktualisieren" : info.notes)
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build());
        } catch (Exception ignored) { }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            try {
                notifyIfNew(this, UpdateChecker.fetchLatest());
            } catch (Exception ignored) { }
            jobFinished(params, false);
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) { return true; }
}
