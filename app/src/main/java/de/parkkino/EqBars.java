package de.parkkino;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/** Kleine "Musik läuft"-Anzeige: vier tanzende Balken im Neon-Verlauf (ruhig, wenn pausiert). */
final class EqBars extends View {

    private static final int BARS = 4;
    private static final float[] SPEED = {0.0071f, 0.0093f, 0.0058f, 0.0081f};
    private static final float[] PHASE = {0f, 1.7f, 3.1f, 4.6f};
    private static final long FRAME_MS = 66;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private boolean playing;

    EqBars(Context ctx) {
        super(ctx);
    }

    void setPlaying(boolean p) {
        if (p == playing) return;
        playing = p;
        invalidate();
    }

    boolean isPlaying() { return playing; }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        paint.setShader(new LinearGradient(0, h, 0, 0, new int[]{0xFF22D3EE, 0xFF8B5CF6, 0xFFFF2E63},
                null, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float gap = w * 0.12f, bw = (w - gap * (BARS - 1)) / BARS;
        long t = SystemClock.uptimeMillis();
        for (int i = 0; i < BARS; i++) {
            float level = playing
                    ? 0.25f + 0.75f * (0.5f + 0.5f * (float) Math.sin(t * SPEED[i] + PHASE[i]))
                    : 0.18f;
            float x = i * (bw + gap);
            r.set(x, h - h * level, x + bw, h);
            c.drawRoundRect(r, bw / 2f, bw / 2f, paint);
        }
        // ~15 Bilder pro Sekunde reichen fürs Tanzen – spart Strom und Bild-Übertragung zum Auto
        if (playing && isShown()) postInvalidateDelayed(FRAME_MS);
    }
}
