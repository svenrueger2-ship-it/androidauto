package de.parkkino;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.View;

/**
 * Tacho fürs Sperrbild im Cockpit-Stil: schlanker 240°-Bogen mit Neon-Verlauf und weichem Leuchten,
 * feine Skala außen, Marke fürs Höchsttempo der Fahrt, Umgebungslicht in der Farbe des Tempos
 * und eine große, helle Zahl in der Mitte.
 */
class SpeedRing extends View {

    static final int MAX = 200;
    private static final float START = 150f, SWEEP = 240f;
    private static final float OFF = 12f;                   // Verlauf beginnt etwas vor dem Bogen (runde Kappe)
    private static final int[] STOPS = {0xFF22D3EE, 0xFF3B82F6, 0xFF8B5CF6, 0xFFFF2E63};
    static final int SRC_CAR = 0xFF34D399, SRC_GPS = 0xFF60A5FA;
    /** Farbstufen für Umgebungslicht und Spitze – gebaut wird jede Stufe nur einmal (kein Müll pro Bild). */
    private static final int STEPS = 48;
    private static final String[] LABELS = {"0", "50", "100", "150", "200"};
    private static final float[] COS = new float[MAX / 10 + 1], SIN = new float[MAX / 10 + 1];

    static {
        for (int i = 0; i < COS.length; i++) {
            double a = Math.toRadians(START + SWEEP * i * 10 / MAX);
            COS[i] = (float) Math.cos(a);
            SIN[i] = (float) Math.sin(a);
        }
    }

    private final Paint ambient = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lens = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint peakMark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chip = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chipLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chipText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBox = new RectF(), chipBox = new RectF();

    private float cx, cy, r, stroke, ambR, labelDy, numDy, chipDy;
    private int kmh = -1, peak;
    private String source = "", text = "–";
    private float shown;            // weich nachlaufender Wert
    private final Shader[] ambientCache = new Shader[STEPS + 1], haloCache = new Shader[STEPS + 1];

    SpeedRing(Context ctx) {
        super(ctx);
        float d = ctx.getResources().getDisplayMetrics().density;
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeCap(Paint.Cap.ROUND);
        track.setColor(0x17FFFFFF);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        tick.setStrokeCap(Paint.Cap.ROUND);
        peakMark.setStrokeCap(Paint.Cap.ROUND);
        label.setColor(0x80FFFFFF);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        num.setColor(Color.WHITE);
        num.setTextAlign(Paint.Align.CENTER);
        num.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        num.setFontFeatureSettings("tnum");
        unit.setColor(0x99FFFFFF);
        unit.setTextAlign(Paint.Align.CENTER);
        unit.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        unit.setLetterSpacing(0.04f);
        chip.setColor(0x12FFFFFF);
        chipLine.setStyle(Paint.Style.STROKE);
        chipLine.setColor(0x26FFFFFF);
        chipText.setColor(0xD9FFFFFF);
        chipText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setMinimumWidth((int) (200 * d));
        setMinimumHeight((int) (180 * d));
    }

    /** Geschwindigkeit (−1 = noch unbekannt) und Quelle ("Tacho"/"GPS"). */
    void setSpeed(int kmh, String source) {
        String src = source == null ? "" : source;
        if (kmh == this.kmh && src.equals(this.source)) return;     // nichts Neues → nicht neu zeichnen
        this.kmh = kmh;
        this.source = src;
        text = kmh < 0 ? "–" : String.valueOf(kmh);
        if (!isAttachedToWindow()) shown = kmh < 0 ? 0 : Math.min(MAX, kmh);   // ohne Animation
        invalidate();
    }

    /** Höchsttempo dieser Fahrt – als feine Marke auf der Skala. */
    void setPeak(int kmh) {
        if (kmh == peak) return;
        peak = kmh;
        invalidate();
    }

    int speed() { return kmh; }

    /** Farbe des Neon-Verlaufs an Stelle f (0…1). */
    static int colorAt(float f) {
        f = Math.max(0f, Math.min(1f, f));
        float p = f * (STOPS.length - 1);
        int i = Math.min(STOPS.length - 2, (int) p);
        return BrowserSurface.blend(STOPS[i], STOPS[i + 1], p - i);
    }

    private static int alpha(int color, int a) {
        return (color & 0x00FFFFFF) | (a << 24);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        // Platzbedarf: Skala reicht bis 1,19·r nach außen, unten sitzt die Quelle bei 0,86·r
        r = Math.min(w / 2.42f, h / 2.1f);
        cx = w / 2f;
        cy = (h - 2.05f * r) / 2f + 1.19f * r;
        stroke = r * 0.105f;
        arcBox.set(cx - r, cy - r, cx + r, cy + r);
        track.setStrokeWidth(stroke);
        arc.setStrokeWidth(stroke);
        label.setTextSize(r * 0.092f);
        num.setTextSize(r * 0.6f);
        unit.setTextSize(r * 0.12f);
        chipText.setTextSize(r * 0.095f);
        chipLine.setStrokeWidth(Math.max(1f, r * 0.008f));

        float[] pos = {0f, OFF / 360f, (OFF + SWEEP / 3f) / 360f, (OFF + SWEEP * 2f / 3f) / 360f, (OFF + SWEEP) / 360f, 1f};
        int[] cols = {STOPS[0], STOPS[0], STOPS[1], STOPS[2], STOPS[3], STOPS[3]};
        SweepGradient sg = new SweepGradient(cx, cy, cols, pos);
        Matrix m = new Matrix();
        m.setRotate(START - OFF, cx, cy);
        sg.setLocalMatrix(m);
        arc.setShader(sg);

        lens.setShader(new RadialGradient(cx, cy - r * 0.35f, r * 1.1f,
                new int[]{0x14FFFFFF, 0x06FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        ambR = Math.min(Math.min(cx, w - cx), Math.min(cy, h - cy) + r * 0.5f);
        java.util.Arrays.fill(ambientCache, null);
        java.util.Arrays.fill(haloCache, null);
        Paint.FontMetrics fm = label.getFontMetrics();
        labelDy = -(fm.ascent + fm.descent) / 2f;
        num.getFontMetrics(fm);
        numDy = -(fm.ascent + fm.descent) / 2f;
        chipText.getFontMetrics(fm);
        chipDy = -(fm.ascent + fm.descent) / 2f;
    }

    /** Umgebungslicht der Farbstufe – um (0,0), beim Zeichnen verschoben. */
    private Shader ambientShader(int step) {
        Shader sh = ambientCache[step];
        if (sh == null) {
            int col = colorAt((float) step / STEPS);
            sh = ambientCache[step] = new RadialGradient(0, 0, ambR, new int[]{alpha(col, 0x3A), alpha(col, 0x14), 0},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        }
        return sh;
    }

    private Shader haloShader(int step) {
        Shader sh = haloCache[step];
        if (sh == null) {
            int col = colorAt((float) step / STEPS);
            sh = haloCache[step] = new RadialGradient(0, 0, stroke * 1.6f, new int[]{alpha(col, 0xCC), alpha(col, 0x40), 0},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        }
        return sh;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (r <= 0) return;
        float target = kmh < 0 ? 0 : Math.min(MAX, kmh);
        shown += (target - shown) * 0.3f;
        if (Math.abs(target - shown) < 0.4f) shown = target;
        float frac = shown / MAX;
        int step = Math.round(frac * STEPS);

        // Umgebungslicht in der Farbe des Tempos (kühl in der Stadt, warm auf der Autobahn)
        if (kmh >= 0) {
            ambient.setShader(ambientShader(step));
            c.save();
            c.translate(cx, cy);
            c.drawCircle(0, 0, ambR, ambient);
            c.restore();
        }
        c.drawCircle(cx, cy, r * 0.93f, lens);

        // Spur und leuchtender Wert-Bogen
        c.drawArc(arcBox, START, SWEEP, false, track);
        float sweep = SWEEP * frac;
        if (kmh >= 0 && shown > 0.5f) {
            arc.setStrokeWidth(stroke * 3.2f);
            arc.setAlpha(0x12);
            c.drawArc(arcBox, START, sweep, false, arc);
            arc.setStrokeWidth(stroke * 2.0f);
            arc.setAlpha(0x2C);
            c.drawArc(arcBox, START, sweep, false, arc);
            arc.setStrokeWidth(stroke);
            arc.setAlpha(0xFF);
            c.drawArc(arcBox, START, sweep, false, arc);
        }

        // Skala außen: fein alle 10, kräftiger alle 50 km/h – Zahlen innen
        for (int v = 0, i = 0; v <= MAX; v += 10, i++) {
            boolean major = v % 50 == 0;
            boolean lit = kmh >= 0 && v <= shown;
            float in = r * (major ? 1.09f : 1.115f), out = r * (major ? 1.19f : 1.165f);
            tick.setStrokeWidth(r * (major ? 0.022f : 0.012f));
            tick.setColor(lit ? alpha(colorAt((float) v / MAX), 0xE6) : (major ? 0x8CFFFFFF : 0x40FFFFFF));
            float cos = COS[i], sin = SIN[i];
            c.drawLine(cx + cos * in, cy + sin * in, cx + cos * out, cy + sin * out, tick);
            if (major) {
                float lr = r * 0.79f;
                c.drawText(LABELS[v / 50], cx + cos * lr, cy + sin * lr + labelDy, label);
            }
        }

        // Höchsttempo der Fahrt: kleine helle Marke außen
        if (peak > 0 && kmh >= 0 && peak > shown + 1) {
            float pf = Math.min(1f, (float) peak / MAX);
            double ang = Math.toRadians(START + SWEEP * pf);
            float cos = (float) Math.cos(ang), sin = (float) Math.sin(ang);
            peakMark.setStrokeWidth(r * 0.03f);
            peakMark.setColor(colorAt(pf));
            c.drawLine(cx + cos * r * 1.075f, cy + sin * r * 1.075f, cx + cos * r * 1.22f, cy + sin * r * 1.22f, peakMark);
        }

        // Leuchtende Spitze
        if (kmh >= 0 && shown > 0.5f) {
            double ang = Math.toRadians(START + sweep);
            float px = cx + (float) Math.cos(ang) * r, py = cy + (float) Math.sin(ang) * r;
            halo.setShader(haloShader(step));
            c.save();
            c.translate(px, py);
            c.drawCircle(0, 0, stroke * 1.6f, halo);
            c.restore();
            dot.setColor(Color.WHITE);
            c.drawCircle(px, py, stroke * 0.34f, dot);
        }

        // Große Zahl, darunter km/h
        float base = cy + numDy - r * 0.07f;
        c.drawText(text, cx, base, num);
        c.drawText(kmh < 0 ? "warte auf Tempo …" : "km/h", cx, base + r * 0.25f, unit);

        // Quelle als Pille unten in der Lücke, mit farbigem Punkt (Tacho grün, GPS blau)
        if (!source.isEmpty()) {
            float ts = chipText.getTextSize();
            float tw = chipText.measureText(source);
            float dotR = ts * 0.28f, gap = ts * 0.45f, pad = ts * 0.85f;
            float wAll = dotR * 2 + gap + tw;
            float yc = cy + r * 0.82f;
            chipBox.set(cx - wAll / 2f - pad, yc - ts * 0.95f, cx + wAll / 2f + pad, yc + ts * 0.95f);
            float rr = chipBox.height() / 2f;
            c.drawRoundRect(chipBox, rr, rr, chip);
            c.drawRoundRect(chipBox, rr, rr, chipLine);
            float x0 = cx - wAll / 2f;
            dot.setColor("GPS".equalsIgnoreCase(source) ? SRC_GPS : SRC_CAR);
            c.drawCircle(x0 + dotR, yc, dotR, dot);
            c.drawText(source, x0 + dotR * 2 + gap, yc + chipDy, chipText);
        }

        if (shown != target) postInvalidateOnAnimation();
    }
}
