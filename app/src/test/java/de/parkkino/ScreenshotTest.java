package de.parkkino;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.widget.FrameLayout;

import androidx.car.app.testing.TestCarContext;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Zeichnet Startbildschirm und Sperrbild in Autodisplay-Größe (800×480) als Bild (nur mit PK_DUMP). */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w800dp-h480dp-land-mdpi")
public class ScreenshotTest {

    private static void set(Object o, String f, Object v) throws Exception {
        Field x = o.getClass() == CarData.class ? CarData.class.getDeclaredField(f) : BrowserSurface.class.getDeclaredField(f);
        x.setAccessible(true);
        x.set(o, v);
    }

    private static Object get(Object o, String f) throws Exception {
        Field x = BrowserSurface.class.getDeclaredField(f);
        x.setAccessible(true);
        return x.get(o);
    }

    private static void call(Object o, String m, Context c) throws Exception {
        Method x = BrowserSurface.class.getDeclaredMethod(m, Context.class);
        x.setAccessible(true);
        x.invoke(o, c);
    }

    private static void call0(Object o, String m) throws Exception {
        Method x = BrowserSurface.class.getDeclaredMethod(m);
        x.setAccessible(true);
        x.invoke(o);
    }

    private static void shot(View v, String file) throws Exception {
        v.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, 800, 480);
        Bitmap b = Bitmap.createBitmap(800, 480, Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        try (FileOutputStream out = new FileOutputStream(file)) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    @Test
    public void bilder() throws Exception {
        String dir = System.getenv("PK_DUMP");
        if (dir == null) return;
        Context app = ApplicationProvider.getApplicationContext();
        TestCarContext car = TestCarContext.createCarContext(app);
        Prefs pr = new Prefs(app);
        pr.parkEnd(System.currentTimeMillis() + 95 * 60_000L);
        // Beispiel-Verlauf (Titel ausgedacht)
        pr.addHistory("Twitch – Live", "https://m.twitch.tv/");
        pr.addHistory("Leuchttürme der Nordsee – Doku", "https://m.youtube.com/watch?v=LeUcHtTuRm1");
        pr.addHistory("Tagesschau – 20 Uhr", "https://www.ardmediathek.de/video/tagesschau");
        pr.lastUrl("https://m.youtube.com/watch?v=AbCdEfGhIjK");
        pr.addHistory("Die schönsten Roadtrips durch die Alpen – 4K", "https://m.youtube.com/watch?v=AbCdEfGhIjK");
        pr.resumeTime("yt:AbCdEfGhIjK", 1234);
        pr.resumeLength("yt:AbCdEfGhIjK", 2710);
        pr.lastTrip(new CarData.Trip(23.4, 26 * 60_000L, 21 * 60_000L, 132,
                System.currentTimeMillis() - 26 * 3_600_000L).toJson());
        String thumb = System.getenv("PK_THUMB");     // Beispiel-Vorschaubild (nur für die Bilder)
        if (thumb != null) {
            java.io.File td = new java.io.File(app.getFilesDir(), "thumbs");
            td.mkdirs();
            java.nio.file.Files.copy(new java.io.File(thumb).toPath(), new java.io.File(td, "AbCdEfGhIjK.jpg").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            String cov = System.getenv("PK_COVER") != null ? System.getenv("PK_COVER") : thumb;
            java.nio.file.Files.copy(new java.io.File(cov).toPath(), new java.io.File(td, "LeUcHtTuRm1.jpg").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }

        BrowserSurface b = new BrowserSurface(car);
        FrameLayout root = new FrameLayout(app);
        set(b, "root", root);
        call(b, "buildWelcome", app);
        shot(root, dir + "/start.png");
        // Erster Start: noch nichts gesehen, noch keine Fahrt → Autokino-Grafik und Tipp
        android.content.SharedPreferences raw = app.getSharedPreferences("parkkino", Context.MODE_PRIVATE);
        String hist = raw.getString("history", null), trip = raw.getString("lastTrip", null);
        raw.edit().remove("history").remove("lastUrl").remove("lastTrip").remove("parkEnd").commit();
        root.removeAllViews();
        call(b, "buildWelcome", app);
        shot(root, dir + "/start-neu.png");
        raw.edit().putString("history", hist).putString("lastTrip", trip)
                .putString("lastUrl", "https://m.youtube.com/watch?v=AbCdEfGhIjK").commit();
        pr.parkEnd(System.currentTimeMillis() + 95 * 60_000L);
        root.removeAllViews();
        call(b, "buildWelcome", app);

        // Vorschau mit Beispiel-Logos (nur wenn ein Ordner mit fertigen Symbolen übergeben wird)
        String icons = System.getenv("PK_ICONS");
        if (icons != null) {
            java.io.File to = new java.io.File(app.getFilesDir(), "icons");
            to.mkdirs();
            for (java.io.File f : new java.io.File(icons).listFiles()) {
                java.nio.file.Files.copy(f.toPath(), new java.io.File(to, f.getName()).toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            root.removeAllViews();
            call(b, "buildWelcome", app);
            shot(root, dir + "/start-logos.png");
        }

        // Neon-Hinweis über dem Startbildschirm
        call(b, "buildHud", app);
        android.widget.TextView hud = (android.widget.TextView) get(b, "hud");
        hud.setText("Weiter bei 12:34");
        hud.setVisibility(android.view.View.VISIBLE);
        shot(root, dir + "/start-hud.png");

        root.removeAllViews();
        final String[] page = {"Die schönsten Roadtrips durch die Alpen – 4K", "https://m.youtube.com/watch?v=AbCdEfGhIjK"};
        set(b, "web", new android.webkit.WebView(app) {
            @Override
            public String getTitle() { return page[0]; }

            @Override
            public String getUrl() { return page[1]; }
        });
        // Beispiel-Fahrdaten (wie sie ein Auto liefern könnte)
        CarData cd = new CarData(null, null);
        cd.fuelPct = 58;
        cd.rangeKm = 412;
        cd.odoKm = 48213;
        cd.model = "Volkswagen Polo";
        cd.tripKm = 23.4;
        cd.maxKmh = 132;
        set(cd, "movingMs", 21 * 60_000L);
        set(cd, "startedAt", android.os.SystemClock.elapsedRealtime() - 26 * 60_000L);
        // Beispiel-Ortung (Richtung Nordost, gut 160 m über dem Meer) und Handy-Akku
        android.location.Location loc = new android.location.Location("gps");
        loc.setLatitude(51.31);
        loc.setLongitude(9.48);
        loc.setAccuracy(5);
        loc.setBearing(52);
        loc.setSpeed(24);
        loc.setAltitude(213);
        cd.onLocation(loc);
        cd.place = "Kassel";
        cd.phonePct = 78;
        cd.phoneCharging = true;
        b.setCarData(cd);
        call(b, "buildLockScreen", app);
        b.setLocked(true);
        b.setSpeed(87, "Tacho");
        set(b, "hasMedia", true);
        set(b, "mediaPlaying", true);
        set(b, "mediaPos", 723.0);
        set(b, "mediaDur", 2710.0);
        call0(b, "updateLockScreen");
        shot(root, dir + "/fahrt.png");
        b.setSpeed(168, "GPS");
        call0(b, "updateLockScreen");
        shot(root, dir + "/fahrt-schnell.png");
        // Auto ohne Tank-/Kilometerdaten (viele liefern sie nicht)
        cd.fuelPct = -1;
        cd.rangeKm = -1;
        cd.odoKm = -1;
        b.setSpeed(52, "Tacho");
        call0(b, "updateLockScreen");
        shot(root, dir + "/fahrt-ohne-tank.png");
        // Handy wird heiß und lädt nicht
        cd.phoneCharging = false;
        cd.phoneTemp = 43;
        call0(b, "updateLockScreen");
        shot(root, dir + "/fahrt-handy-warm.png");
        cd.phoneCharging = true;
        cd.phoneTemp = 33;
        cd.fuelPct = 58;
        cd.rangeKm = 412;
        cd.odoKm = 48213;
        // Andere Seite mit Titelbild (Beispiel: Mediathek – Bild und Titel sind ausgedacht)
        if (thumb != null) {
            String cover = "https://images.example.de/sendung/nordsee.jpg";
            java.io.File td = new java.io.File(app.getFilesDir(), "thumbs");
            String coverFile = System.getenv("PK_COVER") != null ? System.getenv("PK_COVER") : thumb;
            java.nio.file.Files.copy(new java.io.File(coverFile).toPath(),
                    new java.io.File(td, SiteIcons.coverId(cover) + ".jpg").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            page[0] = "Die Nordsee im Winter – Dokumentation";
            page[1] = "https://www.ardmediathek.de/video/beispiel";
            set(b, "mediaCover", cover);
            set(b, "mediaPos", 1250.0);
            set(b, "mediaDur", 2640.0);
            b.setSpeed(74, "Tacho");
            call0(b, "updateLockScreen");
            shot(root, dir + "/fahrt-mediathek.png");
            page[0] = "Die schönsten Roadtrips durch die Alpen – 4K";
            page[1] = "https://m.youtube.com/watch?v=AbCdEfGhIjK";
            set(b, "mediaCover", null);
        }
        b.setSpeed(87, "Tacho");
        set(b, "hasMedia", false);
        b.setSpeed(0, "Tacho");
        b.setSpeedInfo("Keine GPS-Daten vom Handy. Abhilfe: Handy entsperren und Park-Kino einmal öffnen, "
                + "oder ⋮ → Darstellung → Fahrerkennung: Tacho.");
        shot(root, dir + "/hinweis.png");
        if (get(b, "lockRing") == null) throw new AssertionError("kein Tacho-Ring");
    }

    /** Nachbau der Menüliste im Auto mit den neuen Symbolen (die echte Liste zeichnet Android Auto). */
    @Test
    public void menue() throws Exception {
        String dir = System.getenv("PK_DUMP");
        if (dir == null) return;
        Context app = ApplicationProvider.getApplicationContext();
        Object[][] rows = {
                {R.drawable.ic_fullscreen, NeonIcons.VIOLET, "Vollbild", "Ganze Fläche – Knöpfe erscheinen beim Antippen"},
                {R.drawable.ic_apps, NeonIcons.PINK, "Apps", "YouTube, Netflix, Spotify, Favoriten …"},
                {R.drawable.ic_search, NeonIcons.BLUE, "Suchen / Adresse", null},
                {R.drawable.ic_keyboard, NeonIcons.SLATE, "Tastatur", "Kommt auch automatisch bei Textfeldern"},
                {R.drawable.ic_queue, NeonIcons.INDIGO, "Warteschlange (2)", "Später ansehen – läuft automatisch nacheinander"},
                {R.drawable.ic_timer, NeonIcons.AMBER, "Parkuhr: noch 1:35 Std.", "Erinnerung bevor die Parkzeit abläuft"},
                {R.drawable.ic_tabs, NeonIcons.CYAN, "Tabs (2)", "Mehrere Seiten offen halten, z. B. Video + Musik"},
                {R.drawable.ic_history, NeonIcons.TEAL, "Verlauf", "Zuletzt besuchte Seiten"},
                {R.drawable.ic_star, NeonIcons.ORANGE, "Als Favorit speichern", "Die schönsten Roadtrips durch die Alpen – 4K"},
                {R.drawable.ic_play, NeonIcons.GREEN, "Wiedergabe & Klang …", "Tempo 1×, Klang: Normal, Untertitel"},
                {"Aa", NeonIcons.BLUE, "Darstellung …", "Fahrerkennung, Zoom, Dunkelmodus, Werbung"},
                {R.drawable.ic_cast, NeonIcons.PINK, "Handy spiegeln", "Echte Apps im Auto (YouTube-App, Spotify …)"},
                {"GPS", NeonIcons.RED, "Fahrerkennung: Automatisch", "Antippen: Automatisch → Nur GPS → Nur Tacho"},
                {R.drawable.ic_moon, NeonIcons.INDIGO, "Nachtmodus automatisch", "Dunkel, wenn das Auto auf Nacht schaltet"},
                {"EQ", NeonIcons.CYAN, "Klang: Sprache klar", "Antippen: Normal → Sprache klar → Mehr Bass → Mehr Höhen"},
                {R.drawable.ic_phone, NeonIcons.ORANGE, "Bei Anrufen pausieren", "Läuft nach dem Auflegen weiter"},
        };
        int w = 800, rowH = 64, top = 64, h = top + rows.length * rowH + 16;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(0xFF121212);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFFFFFFF);
        p.setTextSize(24);
        p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        c.drawText("←   Menü", 24, 42, p);
        for (int i = 0; i < rows.length; i++) {
            Object[] r = rows[i];
            int y = top + i * rowH;
            Bitmap ic = r[0] instanceof Integer ? NeonIcons.resBitmap(app, (Integer) r[0], (Integer) r[1])
                    : NeonIcons.glyphBitmap((String) r[0], (Integer) r[1]);
            c.drawBitmap(ic, null, new android.graphics.RectF(24, y + 10, 68, y + 54), p);
            p.setColor(0xFFFFFFFF);
            p.setTextSize(19);
            p.setTypeface(android.graphics.Typeface.DEFAULT);
            c.drawText((String) r[2], 88, r[3] == null ? y + 39 : y + 30, p);
            if (r[3] != null) {
                p.setColor(0xFFA0A0A0);
                p.setTextSize(15);
                c.drawText((String) r[3], 88, y + 52, p);
            }
            p.setColor(0xFF2A2A2A);
            c.drawRect(88, y + rowH - 1, w - 24, y + rowH, p);
        }
        try (FileOutputStream out = new FileOutputStream(dir + "/menue.png")) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
