package de.parkkino;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.FileOutputStream;

/** Zeichnet die vier Bereiche der Handy-App wie auf dem Handy (nur mit PK_DUMP). */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h860dp-port-hdpi")
public class PhoneScreenshotTest {

    @Test
    public void handy() throws Exception {
        String dir = System.getenv("PK_DUMP");
        if (dir == null) return;
        Context app = ApplicationProvider.getApplicationContext();
        String icons = System.getenv("PK_ICONS");
        if (icons != null) {
            java.io.File to = new java.io.File(app.getFilesDir(), "icons");
            to.mkdirs();
            for (java.io.File f : new java.io.File(icons).listFiles()) {
                java.nio.file.Files.copy(f.toPath(), new java.io.File(to, f.getName()).toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        Prefs pr = new Prefs(app);
        pr.lastSeenVersion(Integer.MAX_VALUE);
        pr.addFavorite("Sportschau", "https://www.sportschau.de/");
        pr.addFavorite("YouTube Kids", "https://www.youtubekids.com/");
        pr.addPodcast("Lage der Nation", "https://example.org/lage.xml");
        pr.addPodcast("Fest & Flauschig", "https://example.org/ff.xml");
        // Beispiel-Fahrt (ausgedacht)
        pr.lastTrip(new CarData.Trip(23.4, 26 * 60_000L, 21 * 60_000L, 132,
                System.currentTimeMillis() - 2 * 3_600_000L).toJson());
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        ViewGroup content = a.findViewById(android.R.id.content);
        View shell = content.getChildAt(0);
        String[] names = {"handy", "handy-kacheln", "handy-podcasts", "handy-mehr"};
        for (int i = 0; i < names.length; i++) {
            a.showTab(i, false);
            int w = 600, h = 1290;   // 400 × 860 dp bei 1,5
            shell.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            shell.layout(0, 0, w, h);
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.drawColor(0xFF08061A);
            shell.draw(c);
            try (FileOutputStream out = new FileOutputStream(dir + "/" + names[i] + ".png")) {
                b.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
        }
        // Titelbild der "Neu in"-Meldung
        java.lang.reflect.Method m = MainActivity.class.getDeclaredMethod("whatsNewBanner");
        m.setAccessible(true);
        View banner = (View) m.invoke(a);
        banner.measure(View.MeasureSpec.makeMeasureSpec(540, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        banner.layout(0, 0, 540, banner.getMeasuredHeight());
        Bitmap nb = Bitmap.createBitmap(540, banner.getMeasuredHeight(), Bitmap.Config.ARGB_8888);
        Canvas nc = new Canvas(nb);
        nc.drawColor(0xFF141029);
        banner.draw(nc);
        try (FileOutputStream out = new FileOutputStream(dir + "/handy-neu.png")) {
            nb.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
