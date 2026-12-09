package de.parkkino;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.view.accessibility.AccessibilityEvent;

/** Gibt Berührungen vom Autodisplay als Gesten an das gespiegelte Handy weiter. */
public class TouchService extends AccessibilityService {

    private static TouchService instance;

    static boolean isEnabled() { return instance != null; }

    @Override
    protected void onServiceConnected() { instance = this; }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override
    public void onInterrupt() { }

    static boolean tap(float x, float y) {
        Path p = new Path();
        p.moveTo(x, y);
        return gesture(p, 60);
    }

    static boolean swipe(float x1, float y1, float x2, float y2, long ms) {
        Path p = new Path();
        p.moveTo(x1, y1);
        p.lineTo(x2, y2);
        return gesture(p, ms);
    }

    private static boolean gesture(Path p, long ms) {
        TouchService s = instance;
        if (s == null) return false;
        try {
            GestureDescription g = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(p, 0, Math.max(1, ms)))
                    .build();
            return s.dispatchGesture(g, null, null);
        } catch (Exception e) {
            return false;
        }
    }
}
