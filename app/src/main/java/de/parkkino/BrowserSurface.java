package de.parkkino;

import android.annotation.SuppressLint;
import android.app.Presentation;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.SurfaceContainer;

/**
 * Zeichnet einen WebView über ein VirtualDisplay + Presentation auf die Android-Auto-Fläche,
 * leitet Touch-Eingaben weiter und schaltet bei Bedarf auf den gespiegelten Handy-Bildschirm um.
 */
public class BrowserSurface implements MirrorManager.Listener {

    public interface StateListener { void onStateChanged(); }

    static final String HOME = "https://m.youtube.com/";

    private static final String DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/131.0.0.0 Safari/537.36";

    private static final String TOGGLE_JS =
            "(function(){var v=document.querySelector('video');if(v){if(v.paused){v.play()}else{v.pause()}}})();";

    /** Klickt bei YouTube-Werbung auf "Überspringen", sobald der Knopf erscheint. */
    private static final String AD_SKIP_JS =
            "(function(){var b=document.querySelector('.ytp-ad-skip-button,.ytp-ad-skip-button-modern,"
            + ".ytp-skip-ad-button,.ytm-skip-ad-button,button[class*=\"skip-ad\"]');if(b){b.click();}})();";

    private final CarContext carContext;
    private final Prefs prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private StateListener stateListener;

    private VirtualDisplay display;
    private Presentation presentation;
    private Surface carSurface;
    private int width, height, dpi;

    private FrameLayout root;
    private WebView web;
    private TextView lockOverlay;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private String mobileUa;

    private Rect stableArea;
    private boolean locked;

    private final Runnable adLoop = new Runnable() {
        @Override
        public void run() {
            if (web != null && prefs.adSkip()) {
                String u = web.getUrl();
                if (u != null && u.contains("youtube.")) js(AD_SKIP_JS);
            }
            handler.postDelayed(this, 1000);
        }
    };

    public BrowserSurface(CarContext carContext) {
        this.carContext = carContext;
        this.prefs = new Prefs(carContext);
        MirrorManager.get().setListener(this);
        handler.postDelayed(adLoop, 1000);
    }

    public void setStateListener(StateListener l) { stateListener = l; }

    private void stateChanged() {
        if (stateListener != null) stateListener.onStateChanged();
    }

    public Prefs prefs() { return prefs; }

    // ---------------- Fläche ----------------

    public void onSurfaceAvailable(SurfaceContainer c) {
        Surface surface = c.getSurface();
        if (surface == null || c.getWidth() <= 0 || c.getHeight() <= 0) return;
        boolean sizeChanged = c.getWidth() != width || c.getHeight() != height || c.getDpi() != dpi;
        width = c.getWidth();
        height = c.getHeight();
        dpi = c.getDpi();
        carSurface = surface;

        if (display == null) {
            DisplayManager dm = carContext.getSystemService(DisplayManager.class);
            display = dm.createVirtualDisplay("ParkKino", width, height, dpi, null,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
            showPresentation();
        } else if (sizeChanged) {
            display.resize(width, height, dpi);
            showPresentation(); // Presentation beendet sich bei Größenänderung selbst
        }
        route();
        applyPadding();
    }

    public void onSurfaceDestroyed() {
        carSurface = null;
        if (display != null) display.setSurface(null);
        MirrorManager.get().hide();
    }

    public void onStableAreaChanged(Rect area) {
        stableArea = new Rect(area);
        applyPadding();
    }

    /** Entscheidet, wer auf die Autofläche zeichnet: Browser oder gespiegeltes Handy. */
    private void route() {
        if (display == null || carSurface == null) return;
        if (mirroring()) {
            display.setSurface(null);
            MirrorManager.get().showOn(carSurface, width, height, dpi);
        } else {
            MirrorManager.get().hide();
            display.setSurface(carSurface);
        }
    }

    public boolean mirroring() {
        return MirrorManager.get().isActive() && !locked;
    }

    @Override
    public void onMirrorChanged() {
        route();
        stateChanged();
    }

    private void applyPadding() {
        if (root == null || stableArea == null || stableArea.isEmpty()) return;
        root.setPadding(Math.max(0, stableArea.left), Math.max(0, stableArea.top),
                Math.max(0, width - stableArea.right), Math.max(0, height - stableArea.bottom));
    }

    private void showPresentation() {
        if (root != null && root.getParent() instanceof ViewGroup) {
            ((ViewGroup) root.getParent()).removeView(root);
        }
        if (presentation != null) {
            try { presentation.dismiss(); } catch (Exception ignored) { }
        }
        presentation = new Presentation(carContext, display.getDisplay());
        if (root == null) buildViews(presentation.getContext());
        presentation.setContentView(root);
        presentation.show();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void buildViews(Context ctx) {
        root = new FrameLayout(ctx);
        root.setBackgroundColor(Color.BLACK);

        web = new WebView(ctx);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportMultipleWindows(false);
        // "; wv" entfernen, damit Seiten wie im normalen Chrome-Browser ausgeliefert werden
        mobileUa = s.getUserAgentString().replace("; wv", "");
        s.setUserAgentString(prefs.desktop() ? DESKTOP_UA : mobileUa);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String scheme = request.getUrl().getScheme();
                // App-Links (intent://, vnd.youtube://, spotify:) ignorieren – im Browser bleiben
                return !("http".equals(scheme) || "https".equals(scheme));
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                applyZoom();
                remember(url);
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                remember(url);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) {
                    callback.onCustomViewHidden();
                    return;
                }
                customView = view;
                customViewCallback = callback;
                root.addView(view, 1, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                web.setVisibility(View.INVISIBLE);
            }

            @Override
            public void onHideCustomView() {
                hideCustomView();
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                // Kopiergeschützte Videos (Netflix, Prime, Disney+, Spotify) brauchen Widevine
                for (String r : request.getResources()) {
                    if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(r)) {
                        request.grant(new String[]{PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID});
                        return;
                    }
                }
                request.deny();
            }
        });
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        lockOverlay = new TextView(ctx);
        lockOverlay.setBackgroundColor(Color.BLACK);
        lockOverlay.setTextColor(Color.WHITE);
        lockOverlay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        lockOverlay.setGravity(Gravity.CENTER);
        lockOverlay.setText("Fahrzeug in Bewegung – Bild ausgeblendet\nTon läuft weiter\n\nAntippen = Pause / Weiter");
        lockOverlay.setVisibility(locked ? View.VISIBLE : View.GONE);
        root.addView(lockOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        String start = prefs.lastUrl();
        web.loadUrl(start != null ? start : HOME);
    }

    private void remember(String url) {
        if (url != null && url.startsWith("http")) prefs.lastUrl(url);
    }

    private void hideCustomView() {
        if (customView == null) return;
        root.removeView(customView);
        customView = null;
        if (customViewCallback != null) customViewCallback.onCustomViewHidden();
        customViewCallback = null;
        web.setVisibility(View.VISIBLE);
    }

    // ---------------- Eingaben ----------------

    public void click(float x, float y) {
        if (root == null) return;
        if (locked) {          // während der Fahrt: nur Pause/Weiter
            js(TOGGLE_JS);
            return;
        }
        if (mirroring()) {
            if (!MirrorManager.get().tap(x, y)) touchHint();
            return;
        }
        final long down = SystemClock.uptimeMillis();
        dispatch(down, down, MotionEvent.ACTION_DOWN, x, y);
        handler.postDelayed(() ->
                dispatch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y), 60);
    }

    private void touchHint() {
        CarToast.makeText(carContext, "Am Handy in Park-Kino \"Touch-Steuerung aktivieren\"",
                CarToast.LENGTH_LONG).show();
    }

    private void dispatch(long downTime, long eventTime, int action, float x, float y) {
        if (root == null) return;
        MotionEvent ev = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        ev.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        root.dispatchTouchEvent(ev);
        ev.recycle();
    }

    public void scrollBy(float dx, float dy) {
        if (locked) return;
        if (mirroring()) {
            MirrorManager.get().scroll(dx, dy);
            return;
        }
        if (web == null || customView != null) return;
        float d = web.getResources().getDisplayMetrics().density * prefs.zoom() / 100f;
        js("window.scrollBy(" + (dx / d) + "," + (dy / d) + ");");
    }

    public void fling(float vx, float vy) {
        if (locked) return;
        if (mirroring()) {
            MirrorManager.get().fling(vx, vy);
            return;
        }
        if (web == null || customView != null) return;
        float d = web.getResources().getDisplayMetrics().density * prefs.zoom() / 100f;
        js("window.scrollBy({left:" + (-vx * 0.25f / d) + ",top:" + (-vy * 0.25f / d)
                + ",behavior:'smooth'});");
    }

    /** Eine Seite nach oben (-1) / unten (+1) – Alternative zum Wischen. */
    public void scrollPage(int direction) {
        if (locked) return;
        if (mirroring()) {
            MirrorManager.get().page(direction);
            return;
        }
        if (web == null || customView != null) return;
        js("window.scrollBy({top:" + direction + "*window.innerHeight*0.7,behavior:'smooth'});");
    }

    // ---------------- Navigation ----------------

    public void goBack() {
        if (web == null) return;
        if (customView != null) {
            hideCustomView();
        } else if (web.canGoBack()) {
            web.goBack();
        }
    }

    public void reload() {
        if (web != null) web.reload();
    }

    /** Öffnet eine Seite; desktop != null schaltet passend um (z. B. für Netflix). */
    public void open(String url, Boolean desktop) {
        if (web == null) return;
        hideCustomView();
        if (desktop != null && desktop != prefs.desktop()) {
            prefs.desktop(desktop);
            web.getSettings().setUserAgentString(desktop ? DESKTOP_UA : mobileUa);
        }
        web.loadUrl(url);
        stateChanged();
    }

    /** Eingabe aus der Suche: Adresse öffnen oder suchen (auf YouTube, sonst Google). */
    public void search(String input) {
        if (web == null) return;
        String q = input.trim();
        if (q.matches("^(https?://)?[\\w-]+(\\.[\\w-]+)+(/\\S*)?$") && !q.contains(" ")) {
            open(q.startsWith("http") ? q : "https://" + q, null);
            return;
        }
        String cur = web.getUrl();
        if (cur == null || cur.contains("youtube.")) {
            open("https://m.youtube.com/results?search_query=" + Uri.encode(q), null);
        } else {
            open("https://www.google.de/search?q=" + Uri.encode(q), null);
        }
    }

    public String currentUrl() { return web != null ? web.getUrl() : null; }

    public String currentTitle() { return web != null ? web.getTitle() : null; }

    // ---------------- Einstellungen ----------------

    public void setDesktop(boolean d) {
        prefs.desktop(d);
        if (web == null) return;
        web.getSettings().setUserAgentString(d ? DESKTOP_UA : mobileUa);
        web.reload();
    }

    public void changeZoom(int delta) {
        int z = Math.max(50, Math.min(200, prefs.zoom() + delta));
        prefs.zoom(z);
        applyZoom();
    }

    private void applyZoom() {
        js("document.documentElement.style.zoom='" + (prefs.zoom() / 100f) + "';");
    }

    private void js(String code) {
        if (web != null) web.evaluateJavascript(code, null);
    }

    // ---------------- Fahrsperre ----------------

    public void setLocked(boolean l) {
        if (locked == l) return;
        locked = l;
        if (lockOverlay != null) lockOverlay.setVisibility(l ? View.VISIBLE : View.GONE);
        route(); // beim Fahren auch das Spiegelbild ausblenden
    }

    // ---------------- Aufräumen ----------------

    public void release() {
        handler.removeCallbacksAndMessages(null);
        MirrorManager.get().setListener(null);
        MirrorManager.get().hide();
        if (web != null) {
            web.stopLoading();
            web.destroy();
            web = null;
        }
        if (presentation != null) {
            try { presentation.dismiss(); } catch (Exception ignored) { }
            presentation = null;
        }
        if (display != null) {
            display.release();
            display = null;
        }
        root = null;
    }
}
