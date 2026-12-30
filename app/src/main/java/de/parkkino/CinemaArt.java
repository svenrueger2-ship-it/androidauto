package de.parkkino;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import java.util.Random;

/**
 * Das Park-Kino-Bild als Grafik: Autokino bei Nacht – Sternenhimmel mit Mond, Hügel, eine leuchtende
 * Leinwand mit Lichtkegel und Autos von hinten mit roten Rücklichtern. Wird einmal je Größe gezeichnet
 * und danach nur noch als Bild ausgegeben (kostet beim Neuzeichnen fast nichts).
 */
final class CinemaArt extends Drawable {

    private final float density;
    private final float focusX;          // wo die Leinwand steht (0 = links, 1 = rechts)
    private final boolean dim;           // nachts/beim Fahren gedämpfter
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private Bitmap cache;

    CinemaArt(float density, float focusX, boolean dim) {
        this.density = density;
        this.focusX = focusX;
        this.dim = dim;
    }

    @Override
    protected void onBoundsChange(Rect b) {
        if (cache != null && cache.getWidth() == b.width() && cache.getHeight() == b.height()) return;
        cache = null;
        if (b.width() <= 0 || b.height() <= 0) return;
        try {
            cache = Bitmap.createBitmap(b.width(), b.height(), Bitmap.Config.ARGB_8888);
            paint(new Canvas(cache), b.width(), b.height(), density, focusX, dim);
        } catch (OutOfMemoryError e) {
            cache = null;
        }
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        if (cache == null) onBoundsChange(b);
        if (cache != null) c.drawBitmap(cache, b.left, b.top, bmp);
    }

    @Override public void setAlpha(int a) { bmp.setAlpha(a); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter cf) { bmp.setColorFilter(cf); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }

    /** Die ganze Szene auf eine Fläche w × h zeichnen. */
    static void paint(Canvas c, int w, int h, float d, float focusX, boolean dim) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float horizon = h * 0.70f;

        // Himmel: tiefes Blau oben, Violett zum Horizont
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, 0, 0, horizon, new int[]{
                dim ? 0xFF03040C : 0xFF060A26, dim ? 0xFF0D0824 : 0xFF1B1150, dim ? 0xFF2A0D3A : 0xFF5A1A72},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);

        // Farbiges Leuchten am Himmel (Neon-Pink links, Blau rechts)
        glow(c, p, w * 0.08f, h * 0.05f, Math.max(w, h) * 0.55f, dim ? 0x26FF2E63 : 0x4DFF2E63);
        glow(c, p, w * 0.98f, h * 0.18f, Math.max(w, h) * 0.5f, dim ? 0x1F3B82F6 : 0x403B82F6);

        // Sterne – immer an derselben Stelle (fester Zufall)
        Random r = new Random(1977);
        p.setShader(null);
        int stars = (int) (w * h / (d * d) / 900f);
        for (int i = 0; i < stars; i++) {
            float x = r.nextFloat() * w, y = (float) Math.pow(r.nextFloat(), 1.4) * horizon * 0.92f;
            float s = (0.5f + r.nextFloat() * 1.1f) * d;
            int a = 90 + r.nextInt(150);
            p.setColor((a << 24) | (r.nextInt(4) == 0 ? 0xFFD6E0 : 0xFFFFFF));
            c.drawCircle(x, y, s, p);
            if (r.nextInt(14) == 0) {               // ein paar funkeln
                p.setStrokeWidth(Math.max(1f, 0.6f * d));
                p.setColor(0x66FFFFFF);
                c.drawLine(x - s * 4, y, x + s * 4, y, p);
                c.drawLine(x, y - s * 4, x, y + s * 4, p);
            }
        }

        // Mond (Sichel) gegenüber der Leinwand
        float mx = focusX > 0.5f ? w * 0.12f : w * 0.88f, my = h * 0.16f, mr = Math.min(w, h) * 0.055f;
        glow(c, p, mx, my, mr * 4.5f, dim ? 0x22FFF4D6 : 0x40FFF4D6);
        p.setShader(null);
        p.setColor(dim ? 0xFFCFC7B0 : 0xFFFFF4D6);
        Path moon = new Path();
        moon.addCircle(mx, my, mr, Path.Direction.CW);
        Path bite = new Path();
        bite.addCircle(mx + mr * 0.45f, my - mr * 0.25f, mr * 0.92f, Path.Direction.CW);
        moon.op(bite, Path.Op.DIFFERENCE);
        c.drawPath(moon, p);

        // Hügel in zwei Lagen
        hill(c, p, w, h, horizon - h * 0.06f, h * 0.07f, 0.9f, dim ? 0xFF140B2E : 0xFF22124A, 3);
        hill(c, p, w, h, horizon, h * 0.05f, 1.7f, dim ? 0xFF0B0720 : 0xFF140B33, 11);

        // Leinwand mit Leuchten
        float sw = Math.min(w * 0.33f, h * 0.58f), sh = sw * 0.5f;
        float sx = Math.max(sw / 2 + 8 * d, Math.min(w - sw / 2 - 8 * d, w * focusX));
        float sy = horizon - h * 0.10f - sh / 2;
        glow(c, p, sx, sy, sw * 1.15f, dim ? 0x40FF2E63 : 0x80FF2E63);
        p.setShader(null);
        p.setColor(0xFF120A2C);                                         // Pfosten
        c.drawRect(sx - sw * 0.33f, sy + sh / 2, sx - sw * 0.30f, horizon + h * 0.02f, p);
        c.drawRect(sx + sw * 0.30f, sy + sh / 2, sx + sw * 0.33f, horizon + h * 0.02f, p);
        RectF screen = new RectF(sx - sw / 2, sy - sh / 2, sx + sw / 2, sy + sh / 2);
        // weicher Lichtrand um die Leinwand
        RectF halo = new RectF();
        for (int i = 6; i >= 1; i--) {
            float e = i * 3.5f * d;
            halo.set(screen.left - e, screen.top - e, screen.right + e, screen.bottom + e);
            p.setShader(null);
            p.setColor(((dim ? 6 : 12) << 24) | 0xFFC2D6);
            c.drawRoundRect(halo, 4 * d + e, 4 * d + e, p);
        }
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, screen.top, 0, screen.bottom,
                dim ? 0xFFD9D3E6 : 0xFFFFFFFF, dim ? 0xFFC9A3B4 : 0xFFFFD6E0, Shader.TileMode.CLAMP));
        c.drawRoundRect(screen, 4 * d, 4 * d, p);
        // Play-Zeichen auf der Leinwand
        float pr = sh * 0.22f;
        Path play = new Path();
        play.moveTo(sx - pr * 0.6f, sy - pr);
        play.lineTo(sx + pr, sy);
        play.lineTo(sx - pr * 0.6f, sy + pr);
        play.close();
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(sx - pr, sy - pr, sx + pr, sy + pr, 0xFFFF2E63, 0xFFB5179E, Shader.TileMode.CLAMP));
        c.drawPath(play, p);

        // Lichtkegel vom Projektor (hinten zwischen den Autos) zur Leinwand
        Path beam = new Path();
        float bx = sx + (w * 0.5f - sx) * 0.25f, by = h * 0.93f;
        beam.moveTo(bx - 3 * d, by);
        beam.lineTo(screen.left + sw * 0.08f, screen.bottom);
        beam.lineTo(screen.right - sw * 0.08f, screen.bottom);
        beam.lineTo(bx + 3 * d, by);
        beam.close();
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, by, 0, screen.bottom, 0x00FFFFFF, dim ? 0x14FFE4F0 : 0x26FFE4F0, Shader.TileMode.CLAMP));
        c.drawPath(beam, p);

        // Boden
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, horizon, 0, h, dim ? 0x000B0720 : 0x00140B33, 0xFF05040E, Shader.TileMode.CLAMP));
        c.drawRect(0, horizon, w, h, p);

        // Autos von hinten in der ersten Reihe
        float cw = Math.min(w * 0.17f, h * 0.30f);
        float[] cars = {sx - cw * 1.25f, sx + cw * 1.25f, sx - cw * 2.55f, sx + cw * 2.55f};
        for (int i = 0; i < cars.length; i++) {
            float k = i < 2 ? 1f : 0.82f;
            car(c, p, cars[i], h * (i < 2 ? 0.985f : 0.93f), cw * k, d, dim);
        }

        // Vignette: Ränder dunkler, damit Text darauf gut lesbar ist
        p.setColor(0xFFFFFFFF);
        p.setShader(new RadialGradient(w / 2f, h * 0.45f, Math.max(w, h) * 0.75f,
                new int[]{0x00000000, 0x00000000, dim ? 0xA0000000 : 0x80000000}, new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
    }

    private static void glow(Canvas c, Paint p, float x, float y, float r, int color) {
        p.setColor(0xFFFFFFFF);
        p.setShader(new RadialGradient(x, y, r, new int[]{color, color & 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r, p);
    }

    private static void hill(Canvas c, Paint p, int w, int h, float base, float amp, float waves, int color, long seed) {
        Random r = new Random(seed);
        Path path = new Path();
        path.moveTo(0, h);
        path.lineTo(0, base);
        int n = 6;
        float step = w / (float) n;
        for (int i = 0; i < n; i++) {
            float x1 = step * (i + 0.5f), x2 = step * (i + 1);
            float y1 = base - amp * (0.4f + 0.6f * (float) Math.abs(Math.sin((i + 1) * waves + r.nextFloat())));
            path.quadTo(x1, y1, x2, base - amp * 0.2f * r.nextFloat());
        }
        path.lineTo(w, h);
        path.close();
        p.setShader(null);
        p.setColor(color);
        c.drawPath(path, p);
    }

    /** Auto von hinten: Silhouette, Heckscheibe mit Leinwand-Schimmer, leuchtende Rücklichter. */
    private static void car(Canvas c, Paint p, float cx, float bottom, float cw, float d, boolean dim) {
        float ch = cw * 0.62f, left = cx - cw / 2, top = bottom - ch;
        // Rücklicht-Schein auf dem Boden
        p.setColor(0xFFFFFFFF);
        p.setShader(new RadialGradient(cx, bottom, cw * 0.8f, new int[]{dim ? 0x26FF1744 : 0x40FF1744, 0x00FF1744},
                null, Shader.TileMode.CLAMP));
        c.drawCircle(cx, bottom, cw * 0.8f, p);
        p.setShader(null);
        p.setColor(0xFF07050F);
        Path body = new Path();
        body.moveTo(left + cw * 0.22f, top);
        body.lineTo(left + cw * 0.78f, top);
        body.quadTo(left + cw * 0.84f, top, left + cw * 0.87f, top + ch * 0.12f);
        body.lineTo(left + cw * 0.93f, top + ch * 0.38f);
        body.quadTo(left + cw, top + ch * 0.42f, left + cw, top + ch * 0.55f);
        body.lineTo(left + cw, bottom - ch * 0.08f);
        body.lineTo(left, bottom - ch * 0.08f);
        body.lineTo(left, top + ch * 0.55f);
        body.quadTo(left, top + ch * 0.42f, left + cw * 0.07f, top + ch * 0.38f);
        body.lineTo(left + cw * 0.13f, top + ch * 0.12f);
        body.quadTo(left + cw * 0.16f, top, left + cw * 0.22f, top);
        body.close();
        c.drawPath(body, p);
        // Räder
        c.drawRect(left + cw * 0.06f, bottom - ch * 0.1f, left + cw * 0.2f, bottom, p);
        c.drawRect(left + cw * 0.8f, bottom - ch * 0.1f, left + cw * 0.94f, bottom, p);
        // Heckscheibe mit Schimmer der Leinwand
        Path glass = new Path();
        glass.moveTo(left + cw * 0.24f, top + ch * 0.08f);
        glass.lineTo(left + cw * 0.76f, top + ch * 0.08f);
        glass.lineTo(left + cw * 0.84f, top + ch * 0.34f);
        glass.lineTo(left + cw * 0.16f, top + ch * 0.34f);
        glass.close();
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, top, 0, top + ch * 0.34f, dim ? 0xFF3A2C63 : 0xFF5B4596, 0xFF1A1236,
                Shader.TileMode.CLAMP));
        c.drawPath(glass, p);
        // Rücklichter mit Leuchten
        float ly = top + ch * 0.52f, lw = cw * 0.2f, lh = ch * 0.09f;
        for (float lx : new float[]{left + cw * 0.05f, left + cw * 0.75f}) {
            p.setColor(0xFFFFFFFF);
            p.setShader(new RadialGradient(lx + lw / 2, ly + lh / 2, lw * 1.3f,
                    new int[]{dim ? 0x66FF1744 : 0x99FF1744, 0x00FF1744}, null, Shader.TileMode.CLAMP));
            c.drawCircle(lx + lw / 2, ly + lh / 2, lw * 1.3f, p);
            p.setShader(null);
            p.setColor(0xFFFF1744);
            c.drawRoundRect(lx, ly, lx + lw, ly + lh, lh / 2, lh / 2, p);
            p.setColor(0xCCFF8A80);
            c.drawRoundRect(lx + lw * 0.1f, ly + lh * 0.25f, lx + lw * 0.9f, ly + lh * 0.55f, lh / 4, lh / 4, p);
        }
        // Kennzeichen
        p.setColor(dim ? 0xFFA9A9B8 : 0xFFD7D7E0);
        c.drawRect(cx - cw * 0.13f, top + ch * 0.66f, cx + cw * 0.13f, top + ch * 0.78f, p);
    }
}
