package de.parkkino;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;

import androidx.test.core.app.ApplicationProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w800dp-h480dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SiteIconsTest {

    @Test
    public void schluesselJeSeite() {
        assertEquals("youtube.com", SiteIcons.key("https://m.youtube.com/watch?v=1"));
        assertEquals("youtube.com", SiteIcons.key("https://www.youtube.com/"));
        assertEquals("ardmediathek.de", SiteIcons.key("https://www.ardmediathek.de/"));
        assertEquals("zdf.de", SiteIcons.key("https://www.zdf.de/"));
        assertEquals("plus.rtl.de", SiteIcons.key("https://plus.rtl.de/"));
        assertEquals("m.de", SiteIcons.key("https://m.de/"));         // kein Präfix, wenn danach nichts übrig bleibt
        assertNull(SiteIcons.key(null));
        assertNull(SiteIcons.key("kein link"));
    }

    @Test
    public void youtubeVorschau() {
        assertEquals("AbCdEfGhIjK", SiteIcons.youtubeId("https://m.youtube.com/watch?v=AbCdEfGhIjK&t=30"));
        assertEquals("AbCdEfGhIjK", SiteIcons.youtubeId("https://www.youtube.com/watch?list=x&v=AbCdEfGhIjK"));
        assertEquals("AbCdEfGhIjK", SiteIcons.youtubeId("https://youtu.be/AbCdEfGhIjK"));
        assertEquals("AbCdEfGhIjK", SiteIcons.youtubeId("https://m.youtube.com/shorts/AbCdEfGhIjK"));
        assertNull(SiteIcons.youtubeId("https://m.youtube.com/"));
        assertNull(SiteIcons.youtubeId("https://m.youtube.com/watch?v=zu_kurz"));
        assertNull(SiteIcons.youtubeId("https://www.netflix.com/watch?v=AbCdEfGhIjK"));
        assertNull(SiteIcons.youtubeId(null));
    }

    @Test
    public void symbolAdressenAusHtml() {
        String html = "<html><head>"
                + "<link rel=\"icon\" href=\"/favicon-32.png\" sizes=\"32x32\">"
                + "<link rel='shortcut icon' href='/favicon.ico'>"
                + "<link href=\"/img/touch.png\" rel=\"apple-touch-icon\">"
                + "<link rel=\"icon\" type=\"image/svg+xml\" href=\"/logo.svg\">"
                + "<link rel=\"mask-icon\" href=\"/mask.png\">"
                + "<link rel=\"icon\" href=\"https://cdn.example.org/i/192.png?a=1&amp;b=2\" sizes=\"192x192\">"
                + "<link rel=\"stylesheet\" href=\"/s.css\">"
                + "</head></html>";
        List<String> l = SiteIcons.parseIcons(html, "https://www.example.de/start/");
        assertEquals("https://cdn.example.org/i/192.png?a=1&b=2", l.get(0));
        assertEquals("https://www.example.de/img/touch.png", l.get(1));
        assertEquals("https://www.example.de/favicon-32.png", l.get(2));
        assertEquals("https://www.example.de/favicon.ico", l.get(3));
        assertEquals(4, l.size());                                    // kein SVG, keine Maske, kein CSS
    }

    @Test
    public void kachelMitUndOhneSymbol() {
        Bitmap letter = SiteIcons.tile("ZDF", 0xFFF57C00, null);
        assertEquals(SiteIcons.SIZE, letter.getWidth());
        assertEquals("Z", SiteIcons.letters("ZDF"));
        assertEquals("D+", SiteIcons.letters("Disney+"));

        Bitmap full = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        full.eraseColor(Color.BLUE);
        assertTrue(SiteIcons.fullBleed(full));
        Bitmap t = SiteIcons.tile("X", Color.RED, full);
        assertEquals(Color.BLUE, t.getPixel(SiteIcons.SIZE / 2, SiteIcons.SIZE / 2));

        Bitmap logo = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);   // durchsichtig mit Punkt in der Mitte
        logo.setPixel(32, 32, Color.BLACK);
        assertFalse(SiteIcons.fullBleed(logo));
        Bitmap t2 = SiteIcons.tile("X", Color.RED, logo);
        assertEquals(0xFFF7F7FA, t2.getPixel(20, 20));                // heller Hintergrund statt Markenfarbe
    }

    @Test
    public void gespeichertesSymbolWirdGefunden() throws Exception {
        Context app = ApplicationProvider.getApplicationContext();
        assertNull(SiteIcons.cached(app, "https://www.ardmediathek.de/"));
        File dir = new File(app.getFilesDir(), "icons");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        Bitmap b = Bitmap.createBitmap(SiteIcons.SIZE, SiteIcons.SIZE, Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.BLUE);
        try (FileOutputStream out = new FileOutputStream(new File(dir, "ardmediathek.de.png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        assertNotNull(SiteIcons.cached(app, "https://ardmediathek.de/video/xyz"));
        // Auto-Kachel nimmt jetzt das echte Symbol
        assertNotNull(AppsScreen.siteIcon("ARD", 0xFF0D47A1, "https://www.ardmediathek.de/",
                SiteIcons.cached(app, "https://www.ardmediathek.de/")));
    }

    @Test
    public void titelbild() throws Exception {
        assertNull(SiteIcons.coverId(null));
        assertNull(SiteIcons.coverId("http://img.example.de/a.jpg"));        // nur https
        String a = SiteIcons.coverId("https://img.example.de/a.jpg");
        assertTrue(a.matches("c_[0-9a-f]{20}"));
        assertEquals(a, SiteIcons.coverId("https://img.example.de/a.jpg"));
        assertFalse(a.equals(SiteIcons.coverId("https://img.example.de/b.jpg")));

        // große Bilder werden fürs Sperrbild verkleinert
        Bitmap big = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
        big.eraseColor(Color.BLUE);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        big.compress(Bitmap.CompressFormat.JPEG, 80, out);
        Bitmap small = SiteIcons.shrink(out.toByteArray(), 480);
        assertNotNull(small);
        assertEquals(480, small.getWidth());
        assertEquals(270, small.getHeight());
        assertNull(SiteIcons.shrink(new byte[]{1, 2, 3}, 480));

        // gespeichertes Titelbild wird gefunden
        Context app = ApplicationProvider.getApplicationContext();
        File dir = new File(app.getFilesDir(), "thumbs");
        dir.mkdirs();
        try (FileOutputStream f = new FileOutputStream(new File(dir, a + ".jpg"))) {
            small.compress(Bitmap.CompressFormat.JPEG, 85, f);
        }
        assertNotNull(SiteIcons.cover(app, "https://img.example.de/a.jpg"));
        assertNull(SiteIcons.cover(app, "https://img.example.de/b.jpg"));
    }
}
