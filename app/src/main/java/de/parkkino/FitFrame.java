package de.parkkino;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Hält ein festes Layout (entworfen für 480 dp Höhe) auf jedem Autodisplay vollständig sichtbar:
 * Der Inhalt wird in Entwurfsgröße gemessen – Breite passend zum Seitenverhältnis – und dann als
 * Ganzes auf die echte Fläche skaliert. Egal wie dicht das Display ist, nichts rutscht übereinander.
 */
final class FitFrame extends FrameLayout {

    private final float designH, minDesignW;
    private float scale = 1f;

    FitFrame(Context ctx, float designHeightDp, float minDesignWidthDp) {
        super(ctx);
        float d = ctx.getResources().getDisplayMetrics().density;
        designH = designHeightDp * d;
        minDesignW = minDesignWidthDp * d;
    }

    float scale() { return scale; }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec), h = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(w, h);
        if (w <= 0 || h <= 0) return;
        float s = h / designH;
        if (w / s < minDesignW) s = w / minDesignW;      // sehr schmal: nach Breite richten
        scale = s;
        int cw = Math.round(w / s), ch = Math.round(h / s);
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            c.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY));
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, h = b - t;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
            c.layout(0, 0, cw, ch);
            c.setPivotX(0);
            c.setPivotY(0);
            c.setScaleX(scale);
            c.setScaleY(scale);
            // mittig, falls nach Breite skaliert wurde
            c.setTranslationX((w - cw * scale) / 2f);
            c.setTranslationY((h - ch * scale) / 2f);
        }
    }
}
