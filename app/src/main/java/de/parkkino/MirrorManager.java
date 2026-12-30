package de.parkkino;

import android.content.Context;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.projection.MediaProjection;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Surface;

/** Spiegelt den Handy-Bildschirm auf die Android-Auto-Fläche und rechnet Berührungen um. */
public final class MirrorManager {

    public interface Listener { void onMirrorChanged(); }

    private static final MirrorManager INSTANCE = new MirrorManager();
    public static MirrorManager get() { return INSTANCE; }

    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaProjection projection;
    private VirtualDisplay vd;
    private Context appCtx;
    private Listener listener;
    private int w, h;
    private float accX, accY;

    private MirrorManager() { }

    public boolean isActive() { return projection != null; }

    public void setListener(Listener l) { listener = l; }

    /** Nur abmelden, wenn l noch der aktuelle Zuhörer ist. @return true, wenn abgemeldet */
    public boolean removeListener(Listener l) {
        if (listener != l) return false;
        listener = null;
        return true;
    }

    private void changed() {
        main.post(() -> { if (listener != null) listener.onMirrorChanged(); });
    }

    /** Vom MirrorService aufgerufen, sobald die Bildschirmaufnahme erlaubt wurde. */
    void start(Context ctx, MediaProjection mp) {
        main.post(() -> {
            stopInternal();
            appCtx = ctx.getApplicationContext();
            projection = mp;
            mp.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    main.post(() -> {
                        if (projection == mp) {
                            releaseDisplay();
                            projection = null;
                            changed();
                        }
                    });
                }
            }, main);
            changed();
        });
    }

    public void stop() {
        main.post(() -> {
            if (projection == null) return;
            stopInternal();
            changed();
        });
    }

    private void stopInternal() {
        releaseDisplay();
        if (projection != null) {
            MediaProjection p = projection;
            projection = null;
            try { p.stop(); } catch (Exception ignored) { }
        }
    }

    private void releaseDisplay() {
        if (vd != null) {
            try { vd.release(); } catch (Exception ignored) { }
            vd = null;
        }
    }

    /** Zeigt das gespiegelte Handy auf der Autofläche an. */
    void showOn(Surface s, int width, int height, int dpi) {
        if (projection == null || s == null) return;
        w = width;
        h = height;
        try {
            if (vd == null) {
                vd = projection.createVirtualDisplay("ParkKinoMirror", width, height, dpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, s, null, main);
            } else {
                vd.resize(width, height, dpi);
                vd.setSurface(s);
            }
        } catch (Exception e) {
            stopInternal();
            changed();
        }
    }

    /** Gibt die Autofläche wieder frei (z. B. für den Browser oder die Fahrsperre). */
    void hide() {
        if (vd != null) vd.setSurface(null);
    }

    // ---------------- Touch ----------------

    private Point phoneSize() {
        if (appCtx == null) return null;
        Display d = appCtx.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        Point p = new Point();
        d.getRealSize(p);
        return p;
    }

    /** Autokoordinate → Handykoordinate (Bild ist zentriert und seitenrichtig skaliert). */
    private float[] map(float x, float y) {
        Point p = phoneSize();
        if (p == null || w == 0 || h == 0) return null;
        float s = Math.min((float) w / p.x, (float) h / p.y);
        float ox = (w - p.x * s) / 2f, oy = (h - p.y * s) / 2f;
        float px = (x - ox) / s, py = (y - oy) / s;
        if (px < 0 || py < 0 || px >= p.x || py >= p.y) return null;
        return new float[]{px, py, s, p.x, p.y};
    }

    boolean tap(float x, float y) {
        float[] m = map(x, y);
        if (m == null) return TouchService.isEnabled();
        return TouchService.tap(m[0], m[1]);
    }

    private final Runnable flush = () -> {
        float dx = accX, dy = accY;
        accX = accY = 0;
        swipeBy(dx, dy, 180);
    };

    boolean scroll(float dx, float dy) {
        accX += dx;
        accY += dy;
        main.removeCallbacks(flush);
        main.postDelayed(flush, 70);
        return TouchService.isEnabled();
    }

    void fling(float vx, float vy) {
        swipeBy(-vx * 0.15f, -vy * 0.15f, 90);
    }

    void page(int dir) {
        Point p = phoneSize();
        if (p == null) return;
        float s = Math.min((float) w / p.x, (float) h / p.y);
        swipeBy(0, dir * p.y * 0.6f * s, 250);
    }

    private void swipeBy(float dx, float dy, long ms) {
        Point p = phoneSize();
        if (p == null || w == 0) return;
        float s = Math.min((float) w / p.x, (float) h / p.y);
        float cx = p.x / 2f, cy = p.y / 2f;
        float ex = clamp(cx - dx / s, 1, p.x - 1), ey = clamp(cy - dy / s, 1, p.y - 1);
        TouchService.swipe(cx, cy, ex, ey, ms);
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
