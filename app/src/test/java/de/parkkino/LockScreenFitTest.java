package de.parkkino;

import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.car.app.testing.TestCarContext;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Sperrbild auf einem Autodisplay mit höherer Pixeldichte (800×480 Pixel bei 1,5-facher Dichte)
 * und großer Handy-Schrift: Alles muss sichtbar bleiben, nichts darf abgeschnitten werden.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w533dp-h320dp-land-hdpi")
public class LockScreenFitTest {

    private static Field field(Class<?> c, String f) throws Exception {
        Field x = c.getDeclaredField(f);
        x.setAccessible(true);
        return x;
    }

    /** Lage von v im Koordinatensystem von root (ohne Skalierung). */
    private static Rect bounds(View v, View root) {
        Rect r = new Rect(0, 0, v.getWidth(), v.getHeight());
        View cur = v;
        while (cur != root && cur.getParent() instanceof View) {
            r.offset(cur.getLeft(), cur.getTop());
            cur = (View) cur.getParent();
        }
        return r;
    }

    @Test
    public void allesPasstAufsDisplay() throws Exception {
        RuntimeEnvironment.setFontScale(1.3f);           // große Schrift am Handy
        Context app = ApplicationProvider.getApplicationContext();
        TestCarContext car = TestCarContext.createCarContext(app);
        BrowserSurface b = new BrowserSurface(car);
        FrameLayout root = new FrameLayout(app);
        field(BrowserSurface.class, "root").set(b, root);
        field(BrowserSurface.class, "web").set(b, new android.webkit.WebView(app) {
            @Override
            public String getTitle() { return "Die schönsten Roadtrips durch die Alpen – 4K"; }

            @Override
            public String getUrl() { return "https://m.youtube.com/watch?v=AbCdEfGhIjK"; }
        });
        CarData cd = new CarData(null, null);
        cd.model = "Volkswagen Polo";
        cd.tripKm = 23.4;
        cd.maxKmh = 132;
        field(CarData.class, "startedAt").set(cd, android.os.SystemClock.elapsedRealtime() - 26 * 60_000L);
        field(CarData.class, "movingMs").set(cd, 21 * 60_000L);
        android.location.Location loc = new android.location.Location("gps");
        loc.setLatitude(51.31);
        loc.setLongitude(9.48);
        loc.setAccuracy(5);
        loc.setBearing(52);
        loc.setSpeed(24);
        loc.setAltitude(213);
        cd.onLocation(loc);
        cd.place = "Frankfurt am Main";
        cd.phonePct = 78;
        cd.phoneTemp = 44;
        b.setCarData(cd);
        Method build = BrowserSurface.class.getDeclaredMethod("buildLockScreen", Context.class);
        build.setAccessible(true);
        build.invoke(b, app);
        b.setLocked(true);
        b.setSpeed(87, "Tacho");
        field(BrowserSurface.class, "hasMedia").set(b, true);
        field(BrowserSurface.class, "mediaPlaying").set(b, true);
        field(BrowserSurface.class, "mediaPos").set(b, 723.0);
        field(BrowserSurface.class, "mediaDur").set(b, 2710.0);
        Method upd = BrowserSurface.class.getDeclaredMethod("updateLockScreen");
        upd.setAccessible(true);
        upd.invoke(b);

        root.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 800, 480);

        String dir = System.getenv("PK_DUMP");
        if (dir != null) {
            Bitmap bmp = Bitmap.createBitmap(800, 480, Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(bmp));
            try (FileOutputStream out = new FileOutputStream(dir + "/fahrt-hdpi.png")) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
        }

        // Jeder sichtbare Wert links liegt ganz innerhalb seiner Spalte (nicht unter der Leiste)
        View[] big = (View[]) field(BrowserSurface.class, "bigBox").get(b);
        for (View v : big) {
            if (v.getVisibility() != View.VISIBLE) continue;
            View column = (View) v.getParent();
            assertTrue("Wert links abgeschnitten: " + v.getTop() + ".." + v.getBottom() + " in " + column.getHeight(),
                    v.getTop() >= 0 && v.getBottom() <= column.getHeight());
        }
        // Kopfzeile: Akku und Ort passen hinein (der Ort wird notfalls gekürzt)
        View phone = (View) field(BrowserSurface.class, "lockPhone").get(b);
        View topRow = (View) phone.getParent();
        assertTrue("Akku nicht sichtbar", visible(phone) && phone.getWidth() > 0);
        assertTrue("Akku oben abgeschnitten", phone.getLeft() >= 0 && phone.getRight() <= topRow.getWidth());
        android.widget.TextView place = (android.widget.TextView) field(BrowserSurface.class, "lockPlace").get(b);
        assertTrue("Ort fehlt", place.getText().toString().contains("Frankfurt") && place.getWidth() > 0);
        // Rechte Spalte (Läuft gerade) passt in die Mitte
        View media = (View) field(BrowserSurface.class, "lockMedia").get(b);
        View right = (View) media.getParent();
        View mid = (View) right.getParent();
        assertTrue("Läuft-gerade-Spalte abgeschnitten", right.getTop() >= 0 && right.getBottom() <= mid.getHeight());
        // Leiste unten innerhalb des Inhalts
        View strip = (View) field(BrowserSurface.class, "lockStrip").get(b);
        View content = (View) strip.getParent();
        Rect s = bounds(strip, content);
        assertTrue("Leiste unten abgeschnitten", s.bottom <= content.getHeight());
        // Werte in der Leiste werden nicht abgeschnitten
        android.widget.TextView[] values = (android.widget.TextView[]) field(BrowserSurface.class, "cellValue").get(b);
        for (android.widget.TextView t : values) {
            if (!visible(t)) continue;
            float need = t.getPaint().measureText(t.getText().toString());
            assertTrue("Wert zu breit: " + t.getText(), need <= ((View) t.getParent()).getWidth() + 1);
        }
    }

    /** Startbildschirm unter denselben Bedingungen (nur Bild, mit PK_DUMP). */
    @Test
    public void startbildschirm() throws Exception {
        String dir = System.getenv("PK_DUMP");
        if (dir == null) return;
        RuntimeEnvironment.setFontScale(1.3f);
        Context app = ApplicationProvider.getApplicationContext();
        TestCarContext car = TestCarContext.createCarContext(app);
        BrowserSurface b = new BrowserSurface(car);
        FrameLayout root = new FrameLayout(app);
        field(BrowserSurface.class, "root").set(b, root);
        Method build = BrowserSurface.class.getDeclaredMethod("buildWelcome", Context.class);
        build.setAccessible(true);
        build.invoke(b, app);
        root.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 800, 480);
        Bitmap bmp = Bitmap.createBitmap(800, 480, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bmp));
        try (FileOutputStream out = new FileOutputStream(dir + "/start-hdpi.png")) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    /** Antippen trifft trotz Skalierung das richtige Element. */
    @Test
    public void fitFrameTippen() {
        Context app = ApplicationProvider.getApplicationContext();
        float d = app.getResources().getDisplayMetrics().density;      // 1,5
        FitFrame f = new FitFrame(app, 480, 640);
        FrameLayout content = new FrameLayout(app);
        final int[] hits = new int[1];
        final float[] local = new float[2];
        View target = new View(app);
        target.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                hits[0]++;
                local[0] = e.getX();
                local[1] = e.getY();
            }
            return true;
        });
        // Knopf im Entwurf bei (400, 240) dp-Einheiten, 80 × 80 groß
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams((int) (80 * d), (int) (80 * d));
        lp.leftMargin = (int) (360 * d);
        lp.topMargin = (int) (200 * d);
        content.addView(target, lp);
        f.addView(content);
        f.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY));
        f.layout(0, 0, 800, 480);
        assertTrue("verkleinert", f.scale() < 0.7f);
        // Mitte des Knopfs auf dem echten Display
        float x = f.getChildAt(0).getTranslationX() + 400 * d * f.scale();
        float y = f.getChildAt(0).getTranslationY() + 240 * d * f.scale();
        long t = android.os.SystemClock.uptimeMillis();
        android.view.MotionEvent down = android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, x, y, 0);
        android.view.MotionEvent up = android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_UP, x, y, 0);
        f.dispatchTouchEvent(down);
        f.dispatchTouchEvent(up);
        assertTrue("Tipp kommt an", hits[0] == 1);
        assertTrue("genau in der Mitte des Knopfs: " + local[0] + "," + local[1],
                Math.abs(local[0] - 40 * d) < 2 && Math.abs(local[1] - 40 * d) < 2);
        // daneben: kein Treffer
        android.view.MotionEvent d2 = android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 20, 20, 0);
        android.view.MotionEvent u2 = android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_UP, 20, 20, 0);
        f.dispatchTouchEvent(d2);
        f.dispatchTouchEvent(u2);
        assertTrue(hits[0] == 1);
    }

    /** Sichtbar bis hinauf zur Wurzel (isShown() braucht ein Fenster, das es im Test nicht gibt). */
    private static boolean visible(View v) {
        for (View x = v; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) {
            if (x.getVisibility() != View.VISIBLE) return false;
        }
        return true;
    }
}
