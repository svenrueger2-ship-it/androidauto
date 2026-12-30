package de.parkkino;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Große Bildschirmtastatur (QWERTZ) für Eingaben direkt auf dem Autodisplay. */
public class CarKeyboard extends LinearLayout {

    public interface Sink {
        void onText(String s);
        void onBackspace();
        void onEnter();
        void onHide();
    }

    private static final String[][] LETTERS = {
            {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
            {"q", "w", "e", "r", "t", "z", "u", "i", "o", "p", "ü"},
            {"a", "s", "d", "f", "g", "h", "j", "k", "l", "ö", "ä"},
            {"⇧", "y", "x", "c", "v", "b", "n", "m", "ß", "⌫"},
            {"?123", "@", "␣", ".", "↵", "⌄"},
    };
    private static final String[][] SYMBOLS = {
            {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
            {"@", "#", "€", "%", "&", "-", "+", "(", ")", "/"},
            {"*", "\"", "'", ":", ";", "!", "?", "=", "_", ","},
            {"<", ">", "[", "]", "{", "}", "~", "|", "\\", "⌫"},
            {"ABC", "www.", "␣", ".com", "↵", "⌄"},
    };

    private final Sink sink;
    private boolean shift, symbols;

    public CarKeyboard(Context ctx, Sink sink) {
        super(ctx);
        this.sink = sink;
        setOrientation(VERTICAL);
        setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xF2120E26, 0xFA0A0818}));
        int p = dp(3);
        setPadding(p, p, p, p);
        rebuild();
    }

    private void rebuild() {
        removeAllViews();
        for (String[] row : symbols ? SYMBOLS : LETTERS) {
            LinearLayout r = new LinearLayout(getContext());
            r.setOrientation(HORIZONTAL);
            for (String k : row) r.addView(key(k), keyParams(k));
            addView(r, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }
    }

    private LayoutParams keyParams(String k) {
        float w = "␣".equals(k) ? 4f : ("?123".equals(k) || "ABC".equals(k) || "↵".equals(k)
                || "⌫".equals(k) || "⇧".equals(k) || "www.".equals(k) || ".com".equals(k)) ? 1.5f : 1f;
        LayoutParams lp = new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, w);
        int m = dp(2);
        lp.setMargins(m, m, m, m);
        return lp;
    }

    private TextView key(String k) {
        TextView t = new TextView(getContext());
        boolean special = k.length() > 1 || "⇧⌫↵⌄␣".contains(k);
        String label = "␣".equals(k) ? "Leerzeichen"
                : (!special && shift && !symbols) ? k.toUpperCase() : k;
        if ("⇧".equals(k) && shift) label = "⬆";
        t.setText(label);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, special ? 18 : 24);
        GradientDrawable bg;
        if ("↵".equals(k)) {
            bg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFFFF2E63, 0xFF8B5CF6});
        } else {
            bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, special
                    ? new int[]{0xFF221C3D, 0xFF1A1530} : new int[]{0xFF342C5A, 0xFF2A2349});
            bg.setStroke(1, 0x33FFFFFF);
        }
        bg.setCornerRadius(dp(10));
        t.setBackground(bg);
        t.setClickable(true);
        t.setOnClickListener(v -> press(k));
        return t;
    }

    private void press(String k) {
        switch (k) {
            case "⇧": shift = !shift; rebuild(); return;
            case "⌫": sink.onBackspace(); return;
            case "↵": sink.onEnter(); return;
            case "⌄": sink.onHide(); return;
            case "␣": sink.onText(" "); return;
            case "?123": symbols = true; rebuild(); return;
            case "ABC": symbols = false; rebuild(); return;
            default:
                sink.onText(shift && !symbols ? k.toUpperCase() : k);
                if (shift) { shift = false; rebuild(); }
        }
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }
}
