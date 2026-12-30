package de.parkkino;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Schlanker Balken fürs Sperrbild: durchgehend (Video-Fortschritt, Farbverlauf)
 * oder in Segmenten (Tankanzeige, eine Farbe).
 */
final class MeterBar extends View {

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rest = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final int segments;
    private float level;
    private int[] colors = {0xFF22D3EE, 0xFF8B5CF6, 0xFFFF2E63};

    MeterBar(Context ctx, int segments) {
        super(ctx);
        this.segments = segments;
        rest.setColor(0x1FFFFFFF);
    }

    /** Füllstand 0…1 und Farbe(n) – eine Farbe oder ein Verlauf von links nach rechts. */
    void set(float level, int... colors) {
        level = Math.max(0f, Math.min(1f, level));
        boolean newColors = colors.length > 0 && !java.util.Arrays.equals(colors, this.colors);
        // Nur neu zeichnen, wenn sich wirklich ein Pixel ändert (Fortschritt rückt oft um Bruchteile vor)
        boolean moved = segments <= 1 ? Math.round(getWidth() * level) != Math.round(getWidth() * this.level)
                : Math.round(level * segments) != Math.round(this.level * segments);
        boolean empty = (level > 0) != (this.level > 0);
        this.level = level;
        if (newColors) {
            this.colors = colors;
            fill.setShader(null);
        }
        if (newColors || moved || empty) invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        fill.setShader(null);          // Verlauf passt zur Breite – neu bauen
    }

    float level() { return level; }

    private Shader gradient(float w) {
        return new LinearGradient(0, 0, w, 0, colors, null, Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (colors.length == 1) {
            fill.setShader(null);
            fill.setColor(colors[0]);
        } else if (fill.getShader() == null) {
            fill.setShader(gradient(w));        // nur einmal je Breite und Farben
        }
        float rad = h / 2f;
        if (segments <= 1) {
            r.set(0, 0, w, h);
            c.drawRoundRect(r, rad, rad, rest);
            if (level > 0) {
                r.set(0, 0, Math.max(h, w * level), h);
                c.drawRoundRect(r, rad, rad, fill);
            }
            return;
        }
        float gap = h * 0.6f, sw = (w - gap * (segments - 1)) / segments;
        int on = Math.round(level * segments);
        if (level > 0 && on == 0) on = 1;
        for (int i = 0; i < segments; i++) {
            float x = i * (sw + gap);
            r.set(x, 0, x + sw, h);
            c.drawRoundRect(r, rad, rad, i < on ? fill : rest);
        }
    }
}
