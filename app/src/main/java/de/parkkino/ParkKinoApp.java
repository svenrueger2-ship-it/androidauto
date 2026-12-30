package de.parkkino;

import android.app.Application;
import android.os.Build;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Merkt sich Abstürze, damit sie in der Handy-App als Bericht kopiert werden können. */
public class ParkKinoApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                String v;
                try {
                    v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                } catch (Exception x) {
                    v = "?";
                }
                String report = "Park-Kino " + v + " · Android " + Build.VERSION.RELEASE + " · "
                        + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                        + new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(new Date())
                        + " · Thread " + t.getName() + "\n\n" + sw;
                new Prefs(this).crash(report.length() > 6000 ? report.substring(0, 6000) : report);
            } catch (Throwable ignored) { }
            if (previous != null) previous.uncaughtException(t, e);
        });
    }
}
