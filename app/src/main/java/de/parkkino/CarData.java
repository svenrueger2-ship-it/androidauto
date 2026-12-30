package de.parkkino;

import android.content.Intent;
import android.content.IntentFilter;
import android.location.Location;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.car.app.CarContext;
import androidx.car.app.hardware.CarHardwareManager;
import androidx.car.app.hardware.common.CarValue;
import androidx.car.app.hardware.common.OnCarDataAvailableListener;
import androidx.car.app.hardware.info.CarInfo;
import androidx.car.app.hardware.info.EnergyLevel;
import androidx.car.app.hardware.info.Mileage;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Fahrdaten fürs Sperrbild – bewusst nur das Wichtige: Tank, Reichweite und Kilometerstand vom Auto
 * (falls es sie liefert), Strecke, Fahrzeit, Ø-Tempo und Höchsttempo dieser Fahrt, dazu vom Handy
 * Fahrtrichtung, Höhe, Ort und Akku. Nur Anzeige – die Fahrsperre entscheidet unabhängig davon in
 * {@link ParkGuard}.
 */
final class CarData {

    interface Listener { void onCarData(); }

    /** Eine Kachel: Beschriftung, Wert, Farbe (0 = normal). */
    static final class Item {
        final String label, value;
        final int color;
        Item(String label, String value, int color) { this.label = label; this.value = value; this.color = color; }
    }

    static final int WARN = 0xFFFB7185;
    static final String FUEL = "Tank", RANGE = "Reichweite", ODO = "Kilometerstand", TRIP = "Strecke",
            TIME = "Fahrzeit", AVG = "Ø Tempo", TOP = "Höchsttempo", HEADING = "Richtung", ALT = "Höhe";
    private static final long MAX_GAP_MS = 4_000;       // längere Lücken nicht als Fahrt zählen
    private static final long GPS_STALE_MS = 30_000;    // ohne neue Ortung verschwinden Richtung und Höhe
    private static final String[] COMPASS = {"↑ N", "↗ NO", "→ O", "↘ SO", "↓ S", "↙ SW", "← W", "↖ NW"};

    private final CarContext ctx;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private CarInfo info;

    // Vom Auto (−1 = unbekannt)
    float fuelPct = -1, rangeKm = -1, odoKm = -1;
    boolean energyLow;
    String model;

    // Fahrt
    private final long startedAt;
    private long lastSpeedAt = -1, movingMs;
    private int lastKmh = -1, lastShown = -1;
    double tripKm;
    int maxKmh;

    // Vom Handy: Ortung …
    private long fixAt = -1, altitudeAt = -1, geoidAt = -1, placeTriedAt = -1;
    private int heading = -1;                   // Sektor 0–7 (N, NO …), −1 = noch keine Richtung
    private float altitude = Float.NaN;         // geglättet, über Meereshöhe
    private float geoid = Float.NaN;            // Abstand Ellipsoid ↔ Meereshöhe am Ort
    private boolean geoidBusy;
    String place;
    private Location placeAt;
    // … und Akku (alle 20 s abgefragt)
    int phonePct = -1;
    boolean phoneCharging;
    float phoneTemp = Float.NaN;
    private long phoneAt = -1;

    private final OnCarDataAvailableListener<EnergyLevel> energyListener = e -> {
        fuelPct = pct(e.getFuelPercent());
        if (fuelPct < 0) fuelPct = pct(e.getBatteryPercent());
        float r = value(e.getRangeRemainingMeters());
        rangeKm = r < 0 ? -1 : r / 1000f;
        CarValue<Boolean> low = e.getEnergyIsLow();
        energyLow = low != null && low.getStatus() == CarValue.STATUS_SUCCESS && Boolean.TRUE.equals(low.getValue());
        changed();
    };

    private final OnCarDataAvailableListener<Mileage> mileageListener = m -> {
        float o = value(m.getOdometerMeters());
        odoKm = o < 0 ? -1 : o / 1000f;
        changed();
    };

    private final Runnable retry = this::start;
    private long savedAt = -1;

    /** Zusammenfassung einer Fahrt – gespeichert fürs Kino-Home und die Handy-App. */
    static final class Trip {
        final double km;
        final long durationMs, movingMs, endedAt;
        final int maxKmh;

        Trip(double km, long durationMs, long movingMs, int maxKmh, long endedAt) {
            this.km = km;
            this.durationMs = durationMs;
            this.movingMs = movingMs;
            this.maxKmh = maxKmh;
            this.endedAt = endedAt;
        }

        int avgKmh() {
            double h = movingMs / 3_600_000.0;
            return h < 0.005 ? 0 : (int) Math.round(km / h);
        }

        String toJson() {
            try {
                return new org.json.JSONObject().put("km", km).put("ms", durationMs).put("moving", movingMs)
                        .put("max", maxKmh).put("end", endedAt).toString();
            } catch (Exception e) {
                return null;
            }
        }

        static Trip fromJson(String s) {
            if (s == null) return null;
            try {
                org.json.JSONObject o = new org.json.JSONObject(s);
                Trip t = new Trip(o.optDouble("km", 0), o.optLong("ms", 0), o.optLong("moving", 0),
                        o.optInt("max", 0), o.optLong("end", 0));
                return t.km >= MIN_TRIP_KM ? t : null;
            } catch (Exception e) {
                return null;
            }
        }

        /** "heute, 18:40" · "gestern, 07:15" · "Mo., 12:30" · "3. Dez." */
        String when(long nowWall) {
            java.util.Calendar a = java.util.Calendar.getInstance(), b = java.util.Calendar.getInstance();
            a.setTimeInMillis(endedAt);
            b.setTimeInMillis(nowWall);
            int days = (int) Math.round((startOfDay(b) - startOfDay(a)) / 86_400_000.0);
            String time = String.format(Locale.GERMANY, "%02d:%02d", a.get(java.util.Calendar.HOUR_OF_DAY),
                    a.get(java.util.Calendar.MINUTE));
            if (days <= 0) return "heute, " + time;
            if (days == 1) return "gestern, " + time;
            if (days < 7) return new java.text.SimpleDateFormat("EE", Locale.GERMANY).format(a.getTime()) + ", " + time;
            return new java.text.SimpleDateFormat("d. MMM", Locale.GERMANY).format(a.getTime());
        }

        private static long startOfDay(java.util.Calendar c) {
            java.util.Calendar x = (java.util.Calendar) c.clone();
            x.set(java.util.Calendar.HOUR_OF_DAY, 0);
            x.set(java.util.Calendar.MINUTE, 0);
            x.set(java.util.Calendar.SECOND, 0);
            x.set(java.util.Calendar.MILLISECOND, 0);
            return x.getTimeInMillis();
        }
    }

    /** Kürzere "Fahrten" (Rangieren, GPS-Zittern) werden nicht als letzte Fahrt gemerkt. */
    static final double MIN_TRIP_KM = 0.3;

    CarData(CarContext ctx, Listener listener) {
        this.ctx = ctx;
        this.listener = listener;
        this.startedAt = SystemClock.elapsedRealtime();
    }

    /** Daten vom Auto abonnieren; fehlt eine Erlaubnis, später erneut versuchen. */
    void start() {
        if (ctx == null) return;
        boolean ok = true;
        try {
            if (info == null) info = ctx.getCarService(CarHardwareManager.class).getCarInfo();
        } catch (Exception e) {
            main.postDelayed(retry, 15_000);
            return;
        }
        if (model == null) {
            try {
                info.fetchModel(ContextCompat.getMainExecutor(ctx), m -> {
                    String maker = text(m.getManufacturer()), name = text(m.getName());
                    if (name != null) model = (maker != null && !name.startsWith(maker) ? maker + " " : "") + name;
                    changed();
                });
            } catch (Exception ignored) { }
        }
        try {
            info.addEnergyLevelListener(ContextCompat.getMainExecutor(ctx), energyListener);
        } catch (Exception e) {
            ok = false;          // z. B. Erlaubnis "Tankfüllstand" fehlt
        }
        try {
            info.addMileageListener(ContextCompat.getMainExecutor(ctx), mileageListener);
        } catch (Exception e) {
            ok = false;
        }
        if (!ok) {
            stopListeners();
            main.postDelayed(retry, 15_000);
        }
    }

    void stop() {
        main.removeCallbacks(retry);
        stopListeners();
        persist(SystemClock.elapsedRealtime(), System.currentTimeMillis());
    }

    /** Diese Fahrt als "letzte Fahrt" merken (nur, wenn wirklich gefahren wurde). */
    Trip trip(long now, long wall) {
        return tripKm < MIN_TRIP_KM ? null : new Trip(tripKm, now - startedAt, movingMs, maxKmh, wall);
    }

    private void persist(long now, long wall) {
        Trip t = trip(now, wall);
        if (t == null || ctx == null) return;
        savedAt = now;
        try { new Prefs(ctx).lastTrip(t.toJson()); } catch (Exception ignored) { }
    }

    private void stopListeners() {
        if (info == null) return;
        try { info.removeEnergyLevelListener(energyListener); } catch (Exception ignored) { }
        try { info.removeMileageListener(mileageListener); } catch (Exception ignored) { }
    }

    void onSpeed(int kmh, float trueKmh) {
        onSpeed(kmh, trueKmh, SystemClock.elapsedRealtime());
    }

    /** Für Tests: angezeigtes = echtes Tempo. */
    void onSpeed(int kmh, long now) {
        onSpeed(kmh, kmh, now);
    }

    /**
     * Strecke, Fahrzeit und Ø aus dem echten Tempo aufsummieren; das Höchsttempo zählt wie angezeigt
     * (mit Tacho-Abgleich) und erst, wenn es zwei Messungen in Folge erreicht – einzelne Ausreißer
     * zählen nicht. Paketsichtbar für Tests.
     */
    void onSpeed(int kmh, float trueKmh, long now) {
        if (kmh < 0 || trueKmh < 0) return;
        int k = Math.round(trueKmh);
        if (lastSpeedAt >= 0 && lastKmh >= 0) {
            long dt = now - lastSpeedAt;
            if (dt > 0 && dt <= MAX_GAP_MS) {
                tripKm += (lastKmh + k) / 2.0 * dt / 3_600_000.0;
                if (lastKmh >= 3 || k >= 3) movingMs += dt;
            }
        }
        lastSpeedAt = now;
        lastKmh = k;
        if (savedAt < 0 || now - savedAt > 30_000) persist(now, System.currentTimeMillis());   // alle 30 s sichern
        if (lastShown >= 0) {
            int held = Math.min(kmh, lastShown);
            if (held > maxKmh && held < 300) maxKmh = held;
        }
        lastShown = kmh;
    }

    void onLocation(Location loc) {
        onLocation(loc, SystemClock.elapsedRealtime());
    }

    /** Neue Ortung: Fahrtrichtung (nur in Bewegung), Höhe über dem Meer und Ortsname. Paketsichtbar für Tests. */
    void onLocation(Location loc, long now) {
        if (loc == null || (loc.hasAccuracy() && loc.getAccuracy() > 100)) return;
        fixAt = now;
        if (loc.hasBearing() && loc.hasSpeed() && loc.getSpeed() > 1.5f) heading = sector(heading, loc.getBearing());
        if (loc.hasAltitude() && (!loc.hasAccuracy() || loc.getAccuracy() < 50)) {
            float msl;
            if (Build.VERSION.SDK_INT >= 34 && loc.hasMslAltitude()) {
                msl = (float) loc.getMslAltitudeMeters();
            } else {
                updateGeoid(loc, now);
                msl = (float) loc.getAltitude() - (Float.isNaN(geoid) ? fallbackGeoid(loc) : geoid);
            }
            // GPS-Höhe springt gern um ein paar Meter – sanft glätten
            altitude = Float.isNaN(altitude) || now - altitudeAt > GPS_STALE_MS ? msl : altitude + (msl - altitude) * 0.2f;
            altitudeAt = now;
        }
        lookUpPlace(loc, now);
    }

    /** Himmelsrichtung mit etwas Spielraum an den Grenzen, damit sie nicht hin und her springt. */
    static int sector(int current, float bearing) {
        float b = ((bearing % 360) + 360) % 360;
        int s = Math.round(b / 45f) % 8;
        if (current < 0 || s == current) return s;
        float off = Math.abs(b - current * 45f);
        off = Math.min(off, 360 - off);
        return off > 22.5f + 6f ? s : current;
    }

    /**
     * GPS misst die Höhe über dem Erd-Ellipsoid – in Deutschland rund 45 m mehr als über dem Meer.
     * Ab Android 14 rechnet das Handy den genauen Abstand für den Ort aus (im Hintergrund, selten).
     */
    private void updateGeoid(Location loc, long now) {
        if (ctx == null || Build.VERSION.SDK_INT < 34 || geoidBusy) return;
        if (geoidAt >= 0 && now - geoidAt < 300_000) return;
        geoidBusy = true;
        geoidAt = now;
        final Location at = new Location(loc);
        new Thread(() -> {
            float g = Float.NaN;
            try {
                new android.location.altitude.AltitudeConverter().addMslAltitudeToLocation(ctx, at);
                if (at.hasMslAltitude()) g = (float) (at.getAltitude() - at.getMslAltitudeMeters());
            } catch (Throwable ignored) {
                // kein Höhenmodell – Näherung bleibt
            }
            final float found = g;
            main.post(() -> {
                geoidBusy = false;
                if (!Float.isNaN(found) && Math.abs(found) < 120) geoid = found;
            });
        }, "Hoehe").start();
    }

    /** Näherung ohne Höhenmodell: Mitteleuropa ≈ 45 m, sonst unverändert. */
    static float fallbackGeoid(Location loc) {
        double lat = loc.getLatitude(), lon = loc.getLongitude();
        return lat > 45 && lat < 56 && lon > 4 && lon < 17 ? 45f : 0f;
    }

    /** Ortsname im Hintergrund nachschlagen (höchstens alle 3 Minuten, nur nach Ortswechsel). */
    @SuppressWarnings("deprecation")
    private void lookUpPlace(Location loc, long now) {
        if (ctx == null || !android.location.Geocoder.isPresent()) return;
        if (placeTriedAt >= 0 && now - placeTriedAt < 180_000) return;
        if (placeAt != null && place != null && placeAt.distanceTo(loc) < 1_500) return;
        if (loc.hasAccuracy() && loc.getAccuracy() > 60) return;
        placeTriedAt = now;
        final Location at = new Location(loc);
        final android.location.Geocoder g = new android.location.Geocoder(ctx, Locale.GERMANY);
        new Thread(() -> {
            String name = null;
            try {
                List<android.location.Address> a = g.getFromLocation(at.getLatitude(), at.getLongitude(), 1);
                if (a != null && !a.isEmpty()) {
                    android.location.Address x = a.get(0);
                    name = x.getLocality() != null ? x.getLocality()
                            : x.getSubAdminArea() != null ? x.getSubAdminArea() : x.getAdminArea();
                }
            } catch (Exception ignored) {
                // offline – später erneut
            }
            final String found = name;
            main.post(() -> {
                if (found == null) return;
                placeAt = at;
                if (!found.equals(place)) {
                    place = found;
                    changed();
                }
            });
        }, "Ortsname").start();
    }

    /** Akku des Handys: Ladestand, ob es lädt, und Temperatur (wird es zu warm, drosselt es). */
    void refreshPhone(long now) {
        if (ctx == null || (phoneAt >= 0 && now - phoneAt < 20_000)) return;
        phoneAt = now;
        try {
            Intent b = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b == null) return;
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            phonePct = level >= 0 && scale > 0 ? Math.min(100, Math.round(level * 100f / scale)) : -1;
            int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            phoneCharging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
            int t = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
            phoneTemp = t == Integer.MIN_VALUE || t <= 0 ? Float.NaN : t / 10f;
        } catch (Exception ignored) { }
    }

    /** Die Werte in fester Reihenfolge – was fehlt, wird übersprungen. */
    List<Item> items(int max) {
        return items(max, SystemClock.elapsedRealtime());
    }

    List<Item> items(int max, long now) {
        List<Item> out = new ArrayList<>();
        if (fuelPct >= 0) {
            out.add(new Item(FUEL, Math.round(fuelPct) + " %", energyLow || fuelPct < 12 ? WARN : 0));
        }
        if (rangeKm >= 0) out.add(new Item(RANGE, Math.round(rangeKm) + " km", energyLow ? WARN : 0));
        if (odoKm >= 0) out.add(new Item(ODO, String.format(Locale.GERMANY, "%,d km", Math.round(odoKm)), 0));
        out.add(new Item(TRIP, km(tripKm), 0));
        out.add(new Item(TIME, duration(now - startedAt), 0));
        double hours = movingMs / 3_600_000.0;
        out.add(new Item(AVG, hours < 0.005 ? "–" : Math.round(tripKm / hours) + " km/h", 0));
        out.add(new Item(TOP, maxKmh <= 0 ? "–" : maxKmh + " km/h", 0));
        boolean gps = fixAt >= 0 && now - fixAt < GPS_STALE_MS;
        if (gps && heading >= 0) out.add(new Item(HEADING, COMPASS[heading], 0));
        if (gps && !Float.isNaN(altitude) && now - altitudeAt < GPS_STALE_MS) {
            out.add(new Item(ALT, Math.round(altitude) + " m", 0));
        }
        return out.size() > max ? out.subList(0, max) : out;
    }

    static String km(double km) {
        return km < 10 ? String.format(Locale.GERMANY, "%.1f km", km)
                : String.format(Locale.GERMANY, "%d km", Math.round(km));
    }

    static String duration(long ms) {
        long min = Math.max(0, ms) / 60_000;
        return min < 60 ? min + " min" : String.format(Locale.GERMANY, "%d:%02d h", min / 60, min % 60);
    }

    private void changed() {
        if (listener != null) listener.onCarData();
    }

    private static float value(CarValue<Float> v) {
        if (v == null || v.getStatus() != CarValue.STATUS_SUCCESS || v.getValue() == null) return -1;
        return v.getValue();
    }

    private static float pct(CarValue<Float> v) {
        float f = value(v);
        return f < 0 || f > 100 ? -1 : f;
    }

    private static String text(CarValue<String> v) {
        if (v == null || v.getStatus() != CarValue.STATUS_SUCCESS || v.getValue() == null) return null;
        String s = v.getValue().trim();
        return s.isEmpty() ? null : s;
    }
}
