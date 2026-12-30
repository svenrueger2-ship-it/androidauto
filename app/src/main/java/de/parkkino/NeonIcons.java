package de.parkkino;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import androidx.car.app.model.CarIcon;
import androidx.core.graphics.drawable.IconCompat;

import java.util.HashMap;
import java.util.Map;

/**
 * Farbige Menü-Symbole im "Neon"-Stil: abgerundetes Quadrat mit Farbverlauf, darauf ein weißes Symbol
 * (aus res/drawable) oder ein Zeichen. Für Listen im Auto, zwischengespeichert.
 */
final class NeonIcons {

    // Palette
    static final int PINK = 0xFFFF2E63, VIOLET = 0xFF8B5CF6, BLUE = 0xFF3B82F6, CYAN = 0xFF06B6D4,
            GREEN = 0xFF10B981, AMBER = 0xFFF59E0B, ORANGE = 0xFFF97316, RED = 0xFFEF4444,
            INDIGO = 0xFF6366F1, TEAL = 0xFF14B8A6, SLATE = 0xFF64748B, ROSE = 0xFFF43F5E;

    private static final int SIZE = 96;
    private static final Map<String, CarIcon> CACHE = new HashMap<>();

    private NeonIcons() { }

    /** Symbol aus res/drawable auf farbigem Grund. */
    static CarIcon res(Context ctx, int res, int color) {
        String key = "r" + res + "#" + color;
        CarIcon c = CACHE.get(key);
        if (c != null) return c;
        c = new CarIcon.Builder(IconCompat.createWithBitmap(resBitmap(ctx, res, color))).build();
        CACHE.put(key, c);
        return c;
    }

    static Bitmap resBitmap(Context ctx, int res, int color) {
        Bitmap b = base(color);
        Drawable d = ctx.getDrawable(res);
        if (d != null) {
            d = d.mutate();
            d.setTint(Color.WHITE);
            int in = (int) (SIZE * 0.24f);
            d.setBounds(in, in, SIZE - in, SIZE - in);
            d.draw(new Canvas(b));
        }
        return b;
    }

    /** Zeichen (z. B. "Aa", "½", "Z") auf farbigem Grund. */
    static CarIcon glyph(String g, int color) {
        String key = "g" + g + "#" + color;
        CarIcon c = CACHE.get(key);
        if (c != null) return c;
        c = new CarIcon.Builder(IconCompat.createWithBitmap(glyphBitmap(g, color))).build();
        CACHE.put(key, c);
        return c;
    }

    static Bitmap glyphBitmap(String g, int color) {
        Bitmap b = base(color);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTypeface(android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.NORMAL));
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(g.length() > 1 ? SIZE * 0.38f : SIZE * 0.5f);
        float w = p.measureText(g);
        if (w > SIZE * 0.74f) p.setTextSize(p.getTextSize() * SIZE * 0.74f / w);   // lange Texte passend machen
        Paint.FontMetrics fm = p.getFontMetrics();
        cv.drawText(g, SIZE / 2f, SIZE / 2f - (fm.ascent + fm.descent) / 2f, p);
        return b;
    }

    /** Seiten-Logo (falls schon geladen), sonst Buchstaben-Kachel – für Verlauf, Tabs, Warteschlange. */
    static CarIcon site(Context ctx, String title, String url) {
        int color = Radio.isRadio(url) ? AMBER : Podcasts.isPodcast(url) ? VIOLET : colorFor(url);
        Bitmap real = Radio.isRadio(url) || Podcasts.isPodcast(url) ? null : SiteIcons.cached(ctx, url);
        if (real == null) {
            if (Radio.isRadio(url)) return res(ctx, R.drawable.ic_radio, AMBER);
            if (Podcasts.isPodcast(url)) return res(ctx, R.drawable.ic_podcast, VIOLET);
            SiteIcons.fetch(ctx, url, null);           // fürs nächste Mal
        }
        return AppsScreen.siteIcon(title == null || title.isEmpty() ? "?" : title, color, url, real);
    }

    /** Feste Farbe je Seite (gleiche Seite = gleiche Farbe). */
    static int colorFor(String url) {
        for (Services.Service s : Services.ALL) {
            String a = SiteIcons.key(s.url), b = SiteIcons.key(url);
            if (a != null && a.equals(b)) return s.color;
        }
        int[] pal = {PINK, VIOLET, BLUE, CYAN, GREEN, ORANGE, INDIGO, TEAL, ROSE};
        String k = SiteIcons.key(url);
        return pal[Math.abs((k == null ? "" : k).hashCode()) % pal.length];
    }

    private static Bitmap base(int color) {
        Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        RectF r = new RectF(3, 3, SIZE - 3, SIZE - 3);
        p.setShader(new LinearGradient(0, 0, SIZE, SIZE,
                new int[]{BrowserSurface.blend(color, Color.WHITE, 0.25f), color, BrowserSurface.darker(color, 0.6f)},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawRoundRect(r, 24, 24, p);
        p.setShader(new LinearGradient(0, 0, 0, SIZE * 0.55f, 0x44FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawRoundRect(r, 24, 24, p);
        return b;
    }
}
