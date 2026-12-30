package de.parkkino;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class CarDataTest {

    @Test
    public void streckeUndTempo() {
        CarData d = new CarData(null, null);
        long t = 1_000_000;
        // 60 km/h eine Minute lang, Werte jede Sekunde → 1 km
        for (int i = 0; i <= 60; i++) d.onSpeed(60, t + i * 1000L);
        assertEquals(1.0, d.tripKm, 0.01);
        assertEquals(60, d.maxKmh);
        // lange Lücke (z. B. Tunnel ohne Werte) zählt nicht als Strecke
        d.onSpeed(60, t + 120_000);
        assertEquals(1.0, d.tripKm, 0.01);
        List<CarData.Item> it = d.items(9, t + 120_000);
        assertEquals(CarData.TRIP, it.get(0).label);
        assertEquals("1,0 km", it.get(0).value);
        assertEquals(CarData.AVG, it.get(2).label);
        assertEquals("60 km/h", it.get(2).value);
        assertEquals("60 km/h", it.get(3).value);
    }

    @Test
    public void autoDatenZuerst() {
        CarData d = new CarData(null, null);
        d.fuelPct = 8;
        d.rangeKm = 95.4f;
        d.odoKm = 48213.7f;
        List<CarData.Item> it = d.items(6, 0);
        assertEquals(6, it.size());
        assertEquals(CarData.FUEL, it.get(0).label);
        assertEquals("8 %", it.get(0).value);
        assertEquals(CarData.WARN, it.get(0).color);        // fast leer → rot
        assertEquals("95 km", it.get(1).value);
        assertEquals("48.214 km", it.get(2).value);
        assertEquals(CarData.TRIP, it.get(3).label);
        assertTrue(d.items(3, 0).size() == 3);
    }

    @Test
    public void zeitUndStrecke() {
        assertEquals("4,2 km", CarData.km(4.24));
        assertEquals("23 km", CarData.km(23.4));
        assertEquals("42 min", CarData.duration(42 * 60_000L));
        assertEquals("1:05 h", CarData.duration(65 * 60_000L));
    }

    @Test
    public void hoechsttempoOhneAusreisserUndMitAbgleich() {
        CarData d = new CarData(null, null);
        long t = 1_000_000;
        d.onSpeed(105, 100f, t);
        d.onSpeed(105, 100f, t + 1000);
        d.onSpeed(160, 152f, t + 2000);          // einzelner GPS-Ausreißer
        d.onSpeed(106, 101f, t + 3000);
        assertEquals("Höchsttempo wie angezeigt, ohne Ausreißer", 106, d.maxKmh);
        // Strecke mit dem echten Tempo (nicht mit der Tacho-Anzeige): 3 s bei ~100–150 km/h
        assertEquals((100 + 100) / 2.0 / 3600 + (100 + 152) / 2.0 / 3600 + (152 + 101) / 2.0 / 3600, d.tripKm, 0.0005);
    }


    private static android.location.Location fix(float bearing, float speed, double alt) {
        android.location.Location l = new android.location.Location("gps");
        l.setLatitude(51.31);
        l.setLongitude(9.48);
        l.setAccuracy(5);
        l.setBearing(bearing);
        l.setSpeed(speed);
        l.setAltitude(alt);
        return l;
    }

    @Test
    public void richtungUndHoehe() {
        CarData d = new CarData(null, null);
        long t = 5_000_000;
        // Noch keine Ortung → weder Richtung noch Höhe
        for (CarData.Item i : d.items(20, t)) {
            assertTrue(!i.label.equals(CarData.HEADING) && !i.label.equals(CarData.ALT));
        }
        d.onLocation(fix(58, 20, 213), t);
        List<CarData.Item> it = d.items(20, t);
        assertEquals(CarData.HEADING, it.get(it.size() - 2).label);
        assertEquals("↗ NO", it.get(it.size() - 2).value);
        // GPS misst über dem Ellipsoid – in Deutschland rund 45 m abziehen
        assertEquals(CarData.ALT, it.get(it.size() - 1).label);
        assertEquals("168 m", it.get(it.size() - 1).value);
        // Knapp über der Grenze zu Osten (67,5°) springt die Richtung noch nicht um …
        d.onLocation(fix(70, 20, 213), t + 1000);
        assertEquals("↗ NO", value(d, CarData.HEADING, t + 1000));
        // … deutlich darüber schon
        d.onLocation(fix(80, 20, 213), t + 2000);
        assertEquals("→ O", value(d, CarData.HEADING, t + 2000));
        // Im Stand (keine Fahrtrichtung) bleibt die letzte Richtung stehen
        d.onLocation(fix(200, 0, 213), t + 3000);
        assertEquals("→ O", value(d, CarData.HEADING, t + 3000));
        // Höhe wird geglättet: ein einzelner Sprung um 20 m zieht nur ein Stück mit
        d.onLocation(fix(80, 20, 233), t + 4000);
        assertEquals("172 m", value(d, CarData.ALT, t + 4000));
        // Ohne neue Ortung verschwinden beide nach einer Weile
        assertEquals(null, value(d, CarData.HEADING, t + 60_000));
        assertEquals(null, value(d, CarData.ALT, t + 60_000));
        // Zu ungenaue Ortung zählt nicht
        android.location.Location bad = fix(180, 20, 999);
        bad.setAccuracy(500);
        d.onLocation(bad, t + 61_000);
        assertEquals(null, value(d, CarData.HEADING, t + 61_000));
    }

    @Test
    public void richtungsSektoren() {
        assertEquals(0, CarData.sector(-1, 359));
        assertEquals(0, CarData.sector(-1, -10));
        assertEquals(4, CarData.sector(-1, 180));
        assertEquals(7, CarData.sector(-1, 320));
        assertEquals(0, CarData.sector(0, 25));     // Spielraum an der Grenze
        assertEquals(1, CarData.sector(0, 30));
        assertEquals(7, CarData.sector(0, 330));
    }

    private static String value(CarData d, String label, long now) {
        for (CarData.Item i : d.items(20, now)) if (i.label.equals(label)) return i.value;
        return null;
    }

    @Test
    public void letzteFahrt() {
        CarData d = new CarData(null, null);
        long t = 9_000_000;
        assertEquals(null, d.trip(t, 0));                       // noch nicht gefahren
        for (int i = 0; i <= 120; i++) d.onSpeed(60, t + i * 1000L);   // 2 km
        CarData.Trip trip = d.trip(t + 120_000, 1_700_000_000_000L);
        CarData.Trip back = CarData.Trip.fromJson(trip.toJson());
        assertEquals(2.0, back.km, 0.02);
        assertEquals(60, back.maxKmh);
        assertEquals(60, back.avgKmh());
        assertEquals(1_700_000_000_000L, back.endedAt);
        // Kaputte oder zu kurze Einträge werden ignoriert
        assertEquals(null, CarData.Trip.fromJson("{kaputt"));
        assertEquals(null, CarData.Trip.fromJson(new CarData.Trip(0.1, 60_000, 60_000, 20, 1).toJson()));
        // Wann: heute / gestern / Wochentag
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.set(2026, java.util.Calendar.DECEMBER, 22, 18, 40, 0);
        long now = c.getTimeInMillis();
        assertEquals("heute, 18:40", new CarData.Trip(5, 1, 1, 1, now).when(now));
        c.add(java.util.Calendar.DAY_OF_MONTH, -1);
        c.set(java.util.Calendar.HOUR_OF_DAY, 7);
        c.set(java.util.Calendar.MINUTE, 5);
        assertEquals("gestern, 07:05", new CarData.Trip(5, 1, 1, 1, c.getTimeInMillis()).when(now));
        c.add(java.util.Calendar.DAY_OF_MONTH, -2);
        assertTrue(new CarData.Trip(5, 1, 1, 1, c.getTimeInMillis()).when(now).endsWith(", 07:05"));
        c.add(java.util.Calendar.DAY_OF_MONTH, -20);
        assertEquals("29. Nov.", new CarData.Trip(5, 1, 1, 1, c.getTimeInMillis()).when(now));
    }
}
