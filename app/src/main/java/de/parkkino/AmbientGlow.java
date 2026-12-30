package de.parkkino;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Weicher Farbschein im Sperrbild: das Titelbild bis zur Unkenntlichkeit verwischt (nur noch seine
 * Farben), als Licht hinter der Spalte "Läuft gerade" – wie Umgebungslicht im Kino. Kein Videobild.
 * Wird nur neu gezeichnet, wenn sich das Bild ändert.
 */
final class AmbientGlow extends View {

    private static final int W = 8, H = 5;            // so klein bleibt nur noch Farbe übrig
    private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint mask = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();
    private final float fx, fy;
    private Bitmap small;
    private int color;

    /** fx/fy: Mitte des Scheins (Anteil der Breite/Höhe). */
    AmbientGlow(Context ctx, float fx, float fy) {
        super(ctx);
        this.fx = fx;
        this.fy = fy;
        mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
    }

    /** Farben aus diesem Bild nehmen (null = nur die Farbe aus {@link #setColor}). */
    void setImage(Bitmap src) {
        small = src == null ? null : shrink(src);
        invalidate();
    }

    /** Ersatz ohne Bild: ein Schein in dieser Farbe (0 = aus). */
    void setColor(int c) {
        if (c == color && small == null) return;
        color = c;
        small = null;
        updateTint();
        invalidate();
    }

    boolean hasImage() { return small != null; }

    /** In zwei Stufen verkleinern – so werden die Farben gemittelt statt zufällig herausgepickt. */
    static Bitmap shrink(Bitmap src) {
        try {
            Bitmap mid = Bitmap.createScaledBitmap(src, 48, 30, true);
            Bitmap out = Bitmap.createScaledBitmap(mid, W, H, true);
            if (mid != out && mid != src) mid.recycle();
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        float r = Math.max(w, h) * 0.42f;
        mask.setShader(new RadialGradient(w * fx, h * fy, r, new int[]{0xD9000000, 0x66000000, 0x00000000},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        updateTint();
    }

    private void updateTint() {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || color == 0) {
            tint.setShader(null);
            return;
        }
        float r = Math.max(w, h) * 0.4f;
        tint.setShader(new RadialGradient(w * fx, h * fy, r, new int[]{(color & 0x00FFFFFF) | 0x47000000,
                (color & 0x00FFFFFF) | 0x14000000, color & 0x00FFFFFF}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (small == null) {
            if (tint.getShader() != null) c.drawRect(0, 0, w, h, tint);
            return;
        }
        float r = Math.max(w, h) * 0.42f;
        int layer = c.saveLayer(0, 0, w, h, null);
        dst.set(w * fx - r * 1.25f, h * fy - r * 0.8f, w * fx + r * 1.25f, h * fy + r * 0.8f);
        c.drawBitmap(small, null, dst, img);
        c.drawRect(0, 0, w, h, mask);
        c.restoreToCount(layer);
    }
}
