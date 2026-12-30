package de.parkkino;

import android.Manifest;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.hardware.CarHardwareManager;
import androidx.car.app.hardware.common.CarValue;
import androidx.car.app.hardware.common.OnCarDataAvailableListener;
import androidx.car.app.hardware.info.Speed;
import androidx.core.content.ContextCompat;

import java.util.Locale;

/**
 * Erkennt, ob das Fahrzeug fährt.
 *
 * Quelle der Sperre ist wählbar (⋮ → Darstellung → Fahrerkennung):
 *  - Automatisch (Standard): GPS des Handys, solange es brauchbare Daten liefert, sonst der Tacho.
 *  - Nur GPS: der Tacho wird nur angezeigt.
 *  - Nur Tacho.
 *
 * Sicher im Zweifel: Ohne bestätigten Stillstand der gewählten Quelle bleibt das Bild aus (Ton läuft weiter).
 * Reißt der GPS-Empfang ab, bleibt der letzte Zustand.
 */
public class ParkGuard {

    public interface Listener {
        void onLockChanged(boolean locked);
        void onSpeedInfo(String info);
        /** Geschwindigkeit in km/h zur Anzeige und woher sie kommt ("Tacho" / "GPS"). */
        /** Tempo für die Anzeige (mit Tacho-Abgleich) und das echte Tempo (für Strecke und Ø). */
        void onSpeed(int kmh, float trueKmh, String source);
        /** Roher GPS-Wert (nur für Anzeigen wie Richtung und Höhe). */
        default void onLocation(Location loc) { }
    }

    // GPS: sperren, wenn selbst der UNTERE Schätzwert über 9 km/h liegt (2× in Folge),
    // freigeben, wenn selbst der OBERE Schätzwert unter 4 km/h liegt (2× in Folge)
    static final float GPS_LOCK = 2.5f, GPS_UNLOCK = 1.1f;
    static final float GPS_MAX_ACCURACY_M = 100f;
    // Tacho: sperren ab 7 km/h, freigeben unter 3 km/h
    static final float CAR_LOCK = 2.0f, CAR_UNLOCK = 0.8f;
    private static final long CHECK_MS = 5_000, NO_DATA_MS = 12_000;
    private static final long CAR_DISPLAY_MS = 3_000;

    static final int AUTO = 0, GPS = 1, CAR = 2;
    /** So lange gilt GPS im Automatik-Modus als "da". */
    private static final long GPS_FRESH_MS = 10_000;

    /** Die laufende Erkennung – damit das Menü die Quelle umschalten kann. */
    private static ParkGuard current;

    private final CarContext ctx;
    private final Listener listener;
    private final Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private LocationManager locationManager;
    private CarHardwareManager hardware;
    private int mode;
    private boolean locked = true;
    private boolean gpsOn;
    private int gpsFast, gpsSlow;
    private long startedAt, lastUsableFixAt = -1, lastCarSpeedAt = -1;
    private int fixCount;
    private float lastAccuracy = -1, lastSpeedAcc = -1;
    private float lastCarMps = -1;
    private String lastInfo = "";
    private long carRegisteredAt;
    private long lastGpsProviderAt = -1;

    private final Runnable retry = this::tryStartGps;
    private final Runnable carRetry = this::startCar;
    private final Runnable check = this::checkData;

    private final OnCarDataAvailableListener<Speed> carSpeedListener = speed -> {
        final Float disp = value(speed.getDisplaySpeedMetersPerSecond());
        final Float raw = value(speed.getRawSpeedMetersPerSecond());
        if (disp == null && raw == null) return;
        main.post(() -> onCarSpeed(disp, raw));
    };

    /** Das Auto meldet nachweislich den Wert der Tachonadel (Anzeige spürbar über dem Rohwert). */
    private boolean carShowsNeedle;
    private Float lastCarDisp, lastCarRaw;

    private final LocationListener locationListener = new LocationListener() {
        @Override
        public void onLocationChanged(@NonNull Location loc) {
            try { listener.onLocation(loc); } catch (Exception ignored) { }
            onFix(loc);
        }

        @Override
        public void onProviderDisabled(@NonNull String provider) {
            if (!LocationManager.GPS_PROVIDER.equals(provider) || mode != GPS) return;
            set(true);
            info("Standort am Handy ist aus – Bild bleibt zur Sicherheit aus. "
                    + "Standort einschalten oder ⋮ → Darstellung → Fahrerkennung: Automatisch.");
        }

        @Override
        public void onProviderEnabled(@NonNull String provider) {
            if (mode == GPS) info("Warte auf GPS …");
        }
    };

    public ParkGuard(CarContext ctx, Listener listener) {
        this.ctx = ctx;
        this.listener = listener;
        this.prefs = new Prefs(ctx);
    }

    private static Float value(CarValue<Float> v) {
        return v != null && v.getStatus() == CarValue.STATUS_SUCCESS ? v.getValue() : null;
    }

    /** Menü: Quelle der Sperre umschalten. Bis die neue Quelle Stillstand meldet, ist das Bild aus. */
    static void sourceChanged(int mode) {
        if (current != null) current.useMode(mode);
    }

    static String name(int mode) {
        return mode == GPS ? "Nur GPS" : mode == CAR ? "Nur Tacho" : "Automatisch";
    }

    void useMode(int m) {
        prefs.lockSource(m);
        if (m == mode) return;
        mode = m;
        gpsFast = gpsSlow = 0;
        set(true);
        lastInfo = "";
        info("Fahrerkennung: " + name(m) + " – warte auf Stillstand …");
        startedAt = SystemClock.elapsedRealtime();
        if (lastCarMps >= 0 && SystemClock.elapsedRealtime() - lastCarSpeedAt < CAR_DISPLAY_MS) {
            onCarSpeed(lastCarDisp, lastCarRaw);
        }
    }

    private boolean gpsFresh() {
        return lastUsableFixAt >= 0 && SystemClock.elapsedRealtime() - lastUsableFixAt < GPS_FRESH_MS;
    }

    /** Entscheidet gerade GPS? (sonst der Tacho) */
    private boolean gpsDecides() {
        return mode == GPS || (mode == AUTO && gpsFresh());
    }

    /** Faktor für die Anzeige: echtes Tempo → Tachonadel. */
    private float tachoFactor() {
        return 1f + prefs.tachoPlus() / 100f;
    }

    /** Tacho-Wert (nur Anzeige-Wert bekannt). Paketsichtbar für Tests. */
    void onCarSpeed(float mps) {
        onCarSpeed(mps, null);
    }

    /**
     * Tempo vom Auto: Anzeige-Wert (wie die Tachonadel, falls das Auto ihn wirklich liefert) und Rohwert.
     * Die Sperre entscheidet wie bisher mit dem Anzeige-Wert; angezeigt wird die Tachonadel – liefert das
     * Auto sie nicht nachweislich, das echte Tempo mit Tacho-Abgleich. Paketsichtbar für Tests.
     */
    void onCarSpeed(Float disp, Float raw) {
        if (disp == null && raw == null) return;
        lastCarDisp = disp;
        lastCarRaw = raw;
        if (disp != null && raw != null && Math.abs(raw) > 8f && Math.abs(disp) > Math.abs(raw) * 1.01f) {
            carShowsNeedle = true;
        }
        float mps = Math.abs(disp != null ? disp : raw);
        float trueMps = Math.abs(raw != null ? raw : disp);
        float shownMps = disp != null && carShowsNeedle ? Math.abs(disp) : trueMps * tachoFactor();
        lastCarSpeedAt = SystemClock.elapsedRealtime();
        lastCarMps = mps;
        listener.onSpeed(Math.round(shownMps * 3.6f), trueMps * 3.6f, "Tacho");
        if (gpsDecides()) return;                 // nur Anzeige
        info("");
        if (!locked && mps > CAR_LOCK) set(true);
        else if (locked && mps < CAR_UNLOCK) set(false);
    }

    private boolean carDisplayActive() {
        return lastCarSpeedAt >= 0 && SystemClock.elapsedRealtime() - lastCarSpeedAt < CAR_DISPLAY_MS;
    }

    /** Ein GPS-Messwert. Paketsichtbar für Tests. */
    void onFix(Location loc) {
        // GPS und "kombinierter Standort" liefern oft denselben Messwert doppelt: dann nur GPS zählen,
        // sonst würde ein einzelner Ausreißer als "2× in Folge" gelten
        long nowFix = SystemClock.elapsedRealtime();
        if (LocationManager.GPS_PROVIDER.equals(loc.getProvider())) lastGpsProviderAt = nowFix;
        else if (lastGpsProviderAt >= 0 && nowFix - lastGpsProviderAt < 2_000) return;
        fixCount++;
        lastAccuracy = loc.hasAccuracy() ? loc.getAccuracy() : -1;
        if (!loc.hasSpeed()) return;                       // z. B. Standort nur aus WLAN/Mobilfunk
        float sp = loc.getSpeed();
        float acc = loc.hasSpeedAccuracy() ? loc.getSpeedAccuracyMetersPerSecond() : 1.0f;
        lastSpeedAcc = acc;
        if (!carDisplayActive()) listener.onSpeed(Math.round(sp * 3.6f * tachoFactor()), sp * 3.6f, "GPS");
        if (mode == CAR) return;                           // GPS nur Anzeige
        boolean usable = (!loc.hasAccuracy() || loc.getAccuracy() <= GPS_MAX_ACCURACY_M) && acc <= 2f;
        boolean fast = (sp - acc) > GPS_LOCK;
        if (usable || fast) {
            boolean takeover = mode == AUTO && !gpsFresh();
            lastUsableFixAt = SystemClock.elapsedRealtime();
            if (takeover) gpsFast = gpsSlow = 0;           // GPS übernimmt vom Tacho
            info("");
        } else if (!gpsDecides()) {
            return;                                        // Tacho entscheidet weiter
        }
        if (!locked) {
            // Sperren zählt bei jedem Empfang – im Zweifel lieber sperren
            gpsFast = fast ? gpsFast + 1 : 0;
            if (gpsFast >= 2) set(true);
        } else {
            gpsSlow = usable && ((sp + acc) < GPS_UNLOCK || sp < 0.3f) ? gpsSlow + 1 : 0;
            if (gpsSlow >= 2) set(false);
        }
    }

    boolean isLocked() {
        return locked;
    }

    private void set(boolean l) {
        if (l == locked) return;
        locked = l;
        gpsFast = gpsSlow = 0;
        listener.onLockChanged(l);
    }

    private void info(String text) {
        if (text.equals(lastInfo)) return;
        lastInfo = text;
        listener.onSpeedInfo(text);
    }

    public void start() {
        current = this;
        mode = prefs.lockSource();
        startedAt = SystemClock.elapsedRealtime();
        listener.onLockChanged(true);
        info(mode == CAR ? "Warte auf Tacho vom Auto …" : mode == GPS ? "Warte auf GPS …" : "Warte auf GPS oder Tacho …");
        startCar();
        tryStartGps();
        main.postDelayed(check, CHECK_MS);
    }

    /** Tacho abonnieren; klappt es nicht (z. B. Erlaubnis fehlt noch), alle 10 s erneut. */
    private void startCar() {
        if (hardware != null) return;
        try {
            CarHardwareManager h = ctx.getCarService(CarHardwareManager.class);
            h.getCarInfo().addSpeedListener(ContextCompat.getMainExecutor(ctx), carSpeedListener);
            hardware = h;
            carRegisteredAt = SystemClock.elapsedRealtime();
        } catch (Exception e) {
            hardware = null;
            main.postDelayed(carRetry, 10_000);
        }
    }

    private void tryStartGps() {
        if (gpsOn) return;
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            main.postDelayed(retry, 10_000);   // erneut prüfen, falls später erlaubt
            return;
        }
        LocationService.start(ctx);
        try {
            if (locationManager == null) locationManager = ctx.getSystemService(LocationManager.class);
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0,
                    locationListener, Looper.getMainLooper());
            if (android.os.Build.VERSION.SDK_INT >= 31
                    && locationManager.hasProvider(LocationManager.FUSED_PROVIDER)) {
                try {
                    locationManager.requestLocationUpdates(LocationManager.FUSED_PROVIDER, 1000, 0,
                            locationListener, Looper.getMainLooper());
                } catch (Exception ignored) { }
            }
            gpsOn = true;
            if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationListener.onProviderDisabled(LocationManager.GPS_PROVIDER);
            }
        } catch (Exception e) {
            gpsOn = false;
            main.postDelayed(retry, 10_000);
        }
    }

    /** Alle 5 s: Erklärt im Sperrbild genau, warum das Bild aus ist und was hilft. */
    private void checkData() {
        main.postDelayed(check, CHECK_MS);
        long now = SystemClock.elapsedRealtime();
        if (now - startedAt < NO_DATA_MS) return;
        boolean carOk = lastCarSpeedAt >= 0 && now - lastCarSpeedAt < NO_DATA_MS;
        if (!carOk && mode != GPS && hardware != null && now - carRegisteredAt > 30_000) {
            // Kein Tacho seit 30 s: neu anmelden (z. B. Erlaubnis wurde inzwischen erteilt)
            try { hardware.getCarInfo().removeSpeedListener(carSpeedListener); } catch (Exception ignored) { }
            hardware = null;
            startCar();
        }
        boolean carPerm = ContextCompat.checkSelfPermission(ctx, "com.google.android.gms.permission.CAR_SPEED")
                == PackageManager.PERMISSION_GRANTED;
        if (mode == CAR || (mode == AUTO && !gpsFresh())) {
            if (carOk) return;
            if (mode == CAR) {
                info(carPerm ? "Das Auto liefert keinen Tacho – Bild bleibt zur Sicherheit aus. "
                        + "Abhilfe: ⋮ → Darstellung → Fahrerkennung: Automatisch."
                        : "Erlaubnis \"Geschwindigkeit des Autos\" fehlt: am Handy Park-Kino öffnen → "
                        + "Berechtigungen → Erteilen.");
                return;
            }
        }
        if (gpsFresh()) return;
        if (!locked) {
            info("Kein GPS-Empfang – du stehst, das Bild bleibt an.");
            return;
        }
        String tacho = mode != AUTO ? " Oder ⋮ → Darstellung → Fahrerkennung: Automatisch."
                : !carPerm ? " Und die Erlaubnis \"Geschwindigkeit des Autos\" fehlt: am Handy Park-Kino öffnen → "
                        + "Berechtigungen → Erteilen."
                : " Auch der Tacho vom Auto kommt nicht an.";
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            info("Standort fehlt – am Handy in Park-Kino \"Berechtigungen\" erteilen." + tacho);
        } else if (fixCount == 0) {
            info("Keine GPS-Daten vom Handy." + tacho);
        } else {
            info(String.format(Locale.GERMANY, "GPS zu ungenau (Ort ±%s, Tempo ±%s).",
                    lastAccuracy < 0 ? "?" : Math.round(lastAccuracy) + " m",
                    lastSpeedAcc < 0 ? "?" : String.format(Locale.GERMANY, "%.1f m/s", lastSpeedAcc)) + tacho);
        }
    }

    public void stop() {
        if (current == this) current = null;
        main.removeCallbacks(retry);
        main.removeCallbacks(carRetry);
        main.removeCallbacks(check);
        if (hardware != null) {
            try { hardware.getCarInfo().removeSpeedListener(carSpeedListener); } catch (Exception ignored) { }
            hardware = null;
        }
        if (gpsOn && locationManager != null) {
            try { locationManager.removeUpdates(locationListener); } catch (Exception ignored) { }
        }
        gpsOn = false;
        LocationService.stop(ctx);
    }
}
