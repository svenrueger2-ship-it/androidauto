package de.parkkino;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.location.Location;
import android.location.LocationManager;
import android.os.Looper;
import android.os.SystemClock;

import androidx.car.app.testing.TestCarContext;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.List;

/** Fahrsperre nur über GPS: sicher im Zweifel, mit Hysterese. */
@RunWith(RobolectricTestRunner.class)
public class ParkGuardTest {

    private final List<Boolean> changes = new ArrayList<>();
    private String info = "";
    private final List<String> shown = new ArrayList<>();

    private final List<Float> trueKmh = new ArrayList<>();

    private ParkGuard guard() {
        return guard(0);
    }

    private ParkGuard guard(int tachoPlus) {
        TestCarContext ctx = TestCarContext.createCarContext(ApplicationProvider.getApplicationContext());
        new Prefs(ctx).tachoPlus(tachoPlus);
        return new ParkGuard(ctx, new ParkGuard.Listener() {
            @Override public void onLockChanged(boolean locked) { changes.add(locked); }
            @Override public void onSpeedInfo(String i) { info = i; }
            @Override public void onSpeed(int kmh, float t, String source) {
                shown.add(source + ":" + kmh);
                trueKmh.add(t);
            }
        });
    }

    @Test
    public void tachoAbgleichNurFuerDieAnzeige() {
        grant();
        ParkGuard g = guard(5);
        g.start();
        g.useMode(ParkGuard.GPS);
        g.onFix(fix(0f));
        g.onFix(fix(0f));
        assertFalse(g.isLocked());
        // GPS misst echte 100 km/h → angezeigt wie die Tachonadel (+5 %), Strecke rechnet mit 100
        g.onFix(fix(100f / 3.6f));
        assertTrue(shown.contains("GPS:105"));
        assertEquals(100f, trueKmh.get(trueKmh.size() - 1), 0.1f);
        g.onFix(fix(100f / 3.6f));
        assertTrue("Sperre unabhängig vom Abgleich", g.isLocked());
        // Auto liefert nur einen Wert (Anzeige = Rohwert) → Abgleich gilt
        g.onCarSpeed(100f / 3.6f, 100f / 3.6f);
        assertTrue(shown.contains("Tacho:105"));
        // Auto liefert die echte Tachonadel (über dem Rohwert) → genau die zeigen, nichts draufrechnen
        g.onCarSpeed(104f / 3.6f, 100f / 3.6f);
        assertEquals("Tacho:104", shown.get(shown.size() - 1));
        g.onCarSpeed(52f / 3.6f, null);
        assertEquals("Tacho:52", shown.get(shown.size() - 1));
        g.stop();
    }

    private static Location fix(float mps) {
        Location l = new Location(LocationManager.GPS_PROVIDER);
        l.setSpeed(mps);
        l.setSpeedAccuracyMetersPerSecond(0.3f);
        l.setAccuracy(8f);
        l.setTime(System.currentTimeMillis());
        l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        return l;
    }

    private void grant() {
        Application app = ApplicationProvider.getApplicationContext();
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION);
        LocationManager lm = app.getSystemService(LocationManager.class);
        shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER, true);
    }

    @Test
    public void ohneStandortBleibtGesperrt() {
        ParkGuard g = guard();
        g.start();
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(16));
        assertTrue(g.isLocked());
        assertTrue(info, info.contains("Standort fehlt"));
        g.stop();
    }

    @Test
    public void startGesperrtBisStillstand() {
        grant();
        ParkGuard g = guard();
        g.start();
        assertTrue(g.isLocked());
        g.onFix(fix(0f));
        assertTrue("ein Messwert reicht nicht", g.isLocked());
        g.onFix(fix(0f));
        assertFalse(g.isLocked());
        g.stop();
    }

    @Test
    public void fahrenSperrtMitHysterese() {
        grant();
        ParkGuard g = guard();
        g.start();
        g.onFix(fix(0f));
        g.onFix(fix(0f));
        assertFalse(g.isLocked());
        g.onFix(fix(5f));             // 18 km/h, einmal → noch nicht
        assertFalse(g.isLocked());
        g.onFix(fix(0f));             // Ausreißer zurückgesetzt
        g.onFix(fix(5f));
        g.onFix(fix(5f));             // 2× in Folge → gesperrt
        assertTrue(g.isLocked());
        g.onFix(fix(2f));             // 7 km/h: weder sperren noch freigeben
        g.onFix(fix(2f));
        assertTrue(g.isLocked());
        g.onFix(fix(0.1f));
        g.onFix(fix(0.1f));
        assertFalse(g.isLocked());
        g.stop();
    }

    @Test
    public void schlechterEmpfangZaehltNicht() {
        grant();
        ParkGuard g = guard();
        g.start();
        Location bad = fix(0f);
        bad.setAccuracy(150f);
        g.onFix(bad);
        g.onFix(bad);
        assertTrue(g.isLocked());
        Location noSpeed = new Location(LocationManager.GPS_PROVIDER);
        g.onFix(noSpeed);
        g.onFix(noSpeed);
        assertTrue(g.isLocked());
        g.stop();
    }

    @Test
    public void standortAusSperrt() {
        grant();
        ParkGuard g = guard();
        g.start();
        g.useMode(ParkGuard.GPS);
        g.onFix(fix(0f));
        g.onFix(fix(0f));
        assertFalse(g.isLocked());
        Application app = ApplicationProvider.getApplicationContext();
        shadowOf(app.getSystemService(LocationManager.class))
                .setProviderEnabled(LocationManager.GPS_PROVIDER, false);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(g.isLocked());
        assertTrue(info.contains("Standort am Handy ist aus"));
        g.stop();
    }

    @Test
    public void tachoNurAnzeigeNieSperre() {
        grant();
        ParkGuard g = guard();
        g.start();
        g.useMode(ParkGuard.GPS);
        g.onCarSpeed(0f);
        g.onCarSpeed(0f);
        assertTrue("Tacho 0 gibt NICHT frei", g.isLocked());
        g.onFix(fix(0f));
        g.onFix(fix(0f));
        assertFalse(g.isLocked());
        g.onCarSpeed(30f);            // 108 km/h am Tacho
        g.onCarSpeed(30f);
        assertFalse("Tacho sperrt NICHT", g.isLocked());
        assertTrue(shown.contains("Tacho:108"));
        assertFalse("GPS-Anzeige tritt hinter den Tacho zurück", shown.contains("GPS:0"));
        g.onFix(fix(5f));
        g.onFix(fix(5f));
        assertTrue("GPS sperrt", g.isLocked());
        g.stop();
    }

    @Test
    public void unterDachMitGroberOrtung() {
        grant();
        ParkGuard g = guard();
        g.start();
        Location l = fix(0f);
        l.setAccuracy(60f);                // Carport / Parkhaus: Ort ungenau, Tempo genau
        g.onFix(l);
        g.onFix(l);
        assertFalse(g.isLocked());
        assertEquals("Hinweis wird nach Messwert gelöscht", "", info);
        Location fast = fix(6f);
        fast.setAccuracy(150f);            // Sperren zählt auch bei schlechtem Empfang
        g.onFix(fast);
        g.onFix(fast);
        assertTrue(g.isLocked());
        Location unsure = fix(0f);
        unsure.setSpeedAccuracyMetersPerSecond(5f);  // Tempo unsicher → keine Freigabe
        g.onFix(unsure);
        g.onFix(unsure);
        assertTrue(g.isLocked());
        g.stop();
    }

    @Test
    public void tachoLoeschtHinweisNicht() {
        ParkGuard g = guard();             // ohne Standort-Erlaubnis
        g.start();
        g.useMode(ParkGuard.GPS);
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(16));
        g.onCarSpeed(0f);
        assertTrue(info.contains("Standort fehlt"));
        assertTrue(g.isLocked());
        g.stop();
    }

    @Test
    public void keineGpsDatenErklaertWarum() {
        grant();
        ParkGuard g = guard();
        g.start();
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(16));
        assertTrue(g.isLocked());
        assertTrue(info, info.contains("Keine GPS-Daten"));
        Location bad = fix(0f);
        bad.setAccuracy(300f);
        g.onFix(bad);
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(6));
        assertTrue(info, info.contains("GPS zu ungenau") && info.contains("300 m"));
        g.stop();
    }

    @Test
    public void tachoAlsQuelleWennGewaehlt() {
        grant();
        ParkGuard g = guard();
        g.start();
        g.useMode(ParkGuard.CAR);
        assertTrue(g.isLocked());
        g.onFix(fix(0f));
        g.onFix(fix(0f));
        assertTrue("GPS zählt dann nicht", g.isLocked());
        g.onCarSpeed(0f);
        assertFalse(g.isLocked());
        g.onCarSpeed(5f);
        assertTrue(g.isLocked());
        g.onCarSpeed(0.5f);
        assertFalse(g.isLocked());
        g.useMode(ParkGuard.GPS);          // zurück zu GPS: erst wieder Stillstand per GPS
        assertTrue(g.isLocked());
        g.onCarSpeed(0f);
        assertTrue(g.isLocked());
        g.onFix(fix(0f));
        g.onFix(fix(0f));
        assertFalse(g.isLocked());
        g.stop();
    }

    @Test
    public void automatikTachoWennKeinGps() {
        grant();
        ParkGuard g = guard();
        g.start();                         // Standard: Automatisch
        g.onCarSpeed(0f);
        assertFalse("ohne GPS entscheidet der Tacho", g.isLocked());
        g.onCarSpeed(5f);
        assertTrue(g.isLocked());
        g.onCarSpeed(0f);
        assertFalse(g.isLocked());
        g.onFix(fix(6f));                  // GPS meldet Fahrt → GPS übernimmt und sperrt
        g.onFix(fix(6f));
        assertTrue(g.isLocked());
        g.onCarSpeed(0f);                  // Tacho kann GPS nicht überstimmen
        assertTrue(g.isLocked());
        g.onFix(fix(0f));
        g.onFix(fix(0f));
        assertFalse(g.isLocked());
        g.stop();
    }

    @Test
    public void doppelteMesswerteZaehlenEinmal() {
        grant();
        ParkGuard g = guard();
        g.start();
        g.useMode(ParkGuard.GPS);
        g.onFix(fix(0f));
        Location fused = fix(0f);
        fused.setProvider("fused");        // derselbe Wert noch einmal über den kombinierten Standort
        g.onFix(fused);
        assertTrue("ein echter Messwert reicht nicht zum Freigeben", g.isLocked());
        g.onFix(fix(0f));
        assertFalse(g.isLocked());
        g.stop();
    }

    @Test
    public void alterStandortGibtNichtFrei() {
        grant();
        Application app = ApplicationProvider.getApplicationContext();
        Location old = fix(0f);
        shadowOf(app.getSystemService(LocationManager.class))
                .simulateLocation(old);    // letzter bekannter Stillstand
        ParkGuard g = guard();
        g.start();
        shadowOf(Looper.getMainLooper()).idle();
        // nur der eine (simulierte) Wert – ohne zweiten frischen Messwert bleibt gesperrt
        assertTrue(g.isLocked());
        g.stop();
    }
}
