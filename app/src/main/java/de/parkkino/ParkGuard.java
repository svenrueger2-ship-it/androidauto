package de.parkkino;

import android.Manifest;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.hardware.CarHardwareManager;
import androidx.car.app.hardware.common.CarValue;
import androidx.car.app.hardware.common.OnCarDataAvailableListener;
import androidx.car.app.hardware.info.Speed;
import androidx.core.content.ContextCompat;

/**
 * Sperrt die Wiedergabe, sobald sich das Fahrzeug bewegt.
 * Quelle 1: Geschwindigkeit vom Auto (Android Auto). Quelle 2 (Fallback): GPS des Handys.
 */
public class ParkGuard {

    public interface Listener { void onLockChanged(boolean locked); }

    /** Sperren ab ca. 7 km/h, wieder freigeben unter ca. 3 km/h. */
    private static final float LOCK_MPS = 2.0f;
    private static final float UNLOCK_MPS = 0.8f;

    private final CarContext ctx;
    private final Listener listener;
    private CarHardwareManager hardware;
    private LocationManager locationManager;
    private long lastCarSpeedAt = -100_000;
    private boolean locked;
    private int gpsFastCount;

    private final OnCarDataAvailableListener<Speed> speedListener = speed -> {
        CarValue<Float> v = speed.getRawSpeedMetersPerSecond();
        if (v.getStatus() == CarValue.STATUS_SUCCESS && v.getValue() != null) {
            lastCarSpeedAt = SystemClock.elapsedRealtime();
            update(Math.abs(v.getValue()));
        }
    };

    private final LocationListener locationListener = new LocationListener() {
        @Override
        public void onLocationChanged(@NonNull Location loc) {
            // GPS nur verwenden, wenn das Auto keine Geschwindigkeit liefert
            if (SystemClock.elapsedRealtime() - lastCarSpeedAt < 5000) return;
            if (!loc.hasSpeed()) return;
            // ungenaue GPS-Werte (Parkhaus, Häuserschlucht) ignorieren
            if (loc.hasSpeedAccuracy() && loc.getSpeedAccuracyMetersPerSecond() > 1.5f) return;
            // GPS springt im Stand gelegentlich: erst nach 2 Messungen in Folge sperren
            float sp = loc.getSpeed();
            gpsFastCount = sp > LOCK_MPS ? gpsFastCount + 1 : 0;
            if (!locked && gpsFastCount < 2) return;
            update(sp);
        }
    };

    public ParkGuard(CarContext ctx, Listener listener) {
        this.ctx = ctx;
        this.listener = listener;
    }

    public void start() {
        try {
            hardware = ctx.getCarService(CarHardwareManager.class);
            hardware.getCarInfo().addSpeedListener(ContextCompat.getMainExecutor(ctx), speedListener);
        } catch (Exception e) {
            hardware = null; // Auto liefert keine Geschwindigkeit / Berechtigung fehlt
        }
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            try {
                locationManager = ctx.getSystemService(LocationManager.class);
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0,
                        locationListener, Looper.getMainLooper());
            } catch (Exception e) {
                locationManager = null;
            }
        }
    }

    public void stop() {
        if (hardware != null) {
            try { hardware.getCarInfo().removeSpeedListener(speedListener); } catch (Exception ignored) { }
        }
        if (locationManager != null) {
            try { locationManager.removeUpdates(locationListener); } catch (Exception ignored) { }
        }
    }

    private void update(float mps) {
        boolean newLocked = locked ? mps > UNLOCK_MPS : mps > LOCK_MPS;
        if (newLocked != locked) {
            locked = newLocked;
            listener.onLockChanged(locked);
        }
    }
}
