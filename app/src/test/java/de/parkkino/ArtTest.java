package de.parkkino;

import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.GraphicsMode;

import java.io.FileOutputStream;

/** Die Autokino-Grafik: wird gezeichnet, ist hell genug an der Leinwand und dunkel am Rand. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ArtTest {

    private static Bitmap draw(int w, int h, float focus, boolean dim) {
        CinemaArt a = new CinemaArt(1f, focus, dim);
        a.setBounds(0, 0, w, h);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        a.draw(new Canvas(b));
        return b;
    }

    @Test
    public void autokino() throws Exception {
        Bitmap b = draw(800, 480, 0.7f, false);
        String dir = System.getenv("PK_DUMP");
        if (dir != null) {
            save(b, dir + "/kunst.png");
            save(draw(800, 480, 0.5f, true), dir + "/kunst-nacht.png");
            save(draw(1080, 520, 0.72f, false), dir + "/kunst-handy.png");
        }
        // Die Leinwand leuchtet (hell, neben dem Play-Zeichen), die Ecken sind dunkel (Text bleibt lesbar)
        int screen = b.getPixel(445, 166);
        assertTrue("Leinwand zu dunkel", Color.red(screen) > 200 && Color.green(screen) > 160);
        int corner = b.getPixel(4, 4);
        assertTrue("Ecke zu hell", Color.red(corner) + Color.green(corner) + Color.blue(corner) < 200);
    }

    private static void save(Bitmap b, String f) throws Exception {
        try (FileOutputStream out = new FileOutputStream(f)) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
