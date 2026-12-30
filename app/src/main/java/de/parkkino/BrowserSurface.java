package de.parkkino;

import android.annotation.SuppressLint;
import android.app.Presentation;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.net.Uri;
import android.os.Build;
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
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.text.TextUtils;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONObject;
import org.json.JSONTokener;

import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.SurfaceContainer;

/**
 * Zeichnet einen WebView über ein VirtualDisplay + Presentation auf die Android-Auto-Fläche,
 * leitet Touch-Eingaben weiter und schaltet bei Bedarf auf den gespiegelten Handy-Bildschirm um.
 */
public class BrowserSurface implements MirrorManager.Listener, Playback.Controls {

    public interface StateListener { void onStateChanged(); }

    static final String HOME = "https://m.youtube.com/";

    private static final String DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/131.0.0.0 Safari/537.36";

    /** Meldet Fokus auf Textfeldern an die App, damit die Tastatur erscheint. */
    private static final String FOCUS_JS =
            "(function(){if(window.__pk)return;window.__pk=1;"
            + "function ed(e){return e&&(e.isContentEditable||e.tagName==='TEXTAREA'||(e.tagName==='INPUT'&&"
            + "!/^(button|submit|checkbox|radio|range|color|file|image|reset|hidden)$/i.test(e.type)));}"
            + "document.addEventListener('focusin',function(v){if(ed(v.target))PK.focus(true);},true);"
            + "if(ed(document.activeElement))PK.focus(true);})();";

    private static final String BACKSPACE_JS =
            "(function(){var e=document.activeElement;if(!e)return;"
            + "if(document.execCommand('delete',false))return;"
            + "if('value' in e){var s=e.selectionStart,t=e.selectionEnd;if(s==null){s=t=e.value.length;}"
            + "if(s===t&&s>0)s--;e.value=e.value.slice(0,s)+e.value.slice(t);e.selectionStart=e.selectionEnd=s;"
            + "e.dispatchEvent(new Event('input',{bubbles:true}));}})();";

    private static final String ENTER_JS =
            "(function(){var e=document.activeElement;if(!e)return;"
            + "var o={key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true,cancelable:true};"
            + "var ok=e.dispatchEvent(new KeyboardEvent('keydown',o));"
            + "e.dispatchEvent(new KeyboardEvent('keypress',o));e.dispatchEvent(new KeyboardEvent('keyup',o));"
            + "if(ok&&e.tagName!=='TEXTAREA'&&e.form){if(e.form.requestSubmit)e.form.requestSubmit();"
            + "else e.form.submit();}})();";

    /** Sucht das wichtigste Video/Audio der Seite (läuft > hat Länge > erstes). */
    private static final String FIND_MEDIA =
            "function pkm(){var b=null,a=document.querySelectorAll('video,audio');for(var i=0;i<a.length;i++){"
            + "var v=a[i];if(v.muted||v.volume===0)continue;"     // stumme Vorschau-Clips überspringen
            + "if(!b||(!v.paused&&b.paused)||(v.duration>0&&!(b.duration>0)))b=v;}return b;}";

    private static final String TOGGLE_JS =
            "(function(){" + FIND_MEDIA + "var s=document.querySelector('[data-testid=\"control-button-playpause\"]');"
            + "if(s){s.click();return}var v=pkm();if(v){if(v.paused){v.play()}else{v.pause()}}})();";
    private static final String PLAY_JS =
            "(function(){" + FIND_MEDIA + "var v=pkm();if(v&&v.paused)v.play();})();";
    private static final String PAUSE_JS =
            "(function(){" + FIND_MEDIA + "var v=pkm();if(v&&!v.paused)v.pause();})();";
    private static final String NEXT_JS =
            "(function(){if(window.__pkNext){__pkNext();return}" + FIND_MEDIA
            + "var b=document.querySelector('.ytp-next-button,[data-testid=\"control-button-skip-forward\"],"
            + "button[aria-label*=\"Nächst\" i],button[aria-label*=\"Next\" i]');"
            + "if(b){b.click();return}var v=pkm();if(v)v.currentTime+=30;})();";
    private static final String PREV_JS =
            "(function(){if(window.__pkPrev){__pkPrev();return}" + FIND_MEDIA
            + "var b=document.querySelector('[data-testid=\"control-button-skip-back\"]');"
            + "if(b){b.click();return}var v=pkm();if(v)v.currentTime=Math.max(0,v.currentTime-10);})();";

    /**
     * Titelbild zum Video (festes Bild wie ein Album-Cover, kein Videobild): erst das Bild, das die Seite
     * fürs Medien-Steuerfeld angibt, dann das Vorschaubild des Videos, dann das Vorschaubild der Seite.
     */
    private static final String COVER_JS =
            "function pkc(v){function abs(s){try{return s?new URL(s,location.href).href:''}catch(x){return ''}}"
            + "var m=null;try{m=navigator.mediaSession&&navigator.mediaSession.metadata}catch(x){}"
            + "var k=location.href+'|'+(v.currentSrc||v.src)+'|'+(m&&m.title)+'|'+(m&&m.artwork?m.artwork.length:0)+'|'+v.poster;"
            + "if(window.__pkcK===k)return window.__pkcV;var r='';"
            + "try{if(m&&m.artwork&&m.artwork.length){var a=m.artwork[m.artwork.length-1];if(a&&a.src)r=abs(a.src);}}catch(x){}"
            + "if(!r&&v.poster)r=abs(v.poster);"
            + "if(!r){var g=document.querySelector('meta[property=\"og:image\"],meta[name=\"twitter:image\"]');r=g?abs(g.content):'';}"
            + "if(r){window.__pkcK=k;window.__pkcV=r;}return r;}";

    /** Liefert den Zustand des Videos als JSON (oder "" ohne Video). */
    private static final String MEDIA_JS =
            "(function(){" + FIND_MEDIA + COVER_JS + "var v=pkm();if(!v||!(v.currentSrc||v.src))return '';"
            + "return JSON.stringify({p:!v.paused&&!v.ended,t:v.currentTime||0,"
            + "d:isFinite(v.duration)?v.duration:0,a:!!document.querySelector('.ad-showing,.ad-interrupting'),"
            + "v:v.tagName==='VIDEO'&&v.videoWidth>0,e:!!v.ended,i:pkc(v)});})()";

    /** Lage des Videos auf der Seite (für den Kino-Tipp), "" ohne sichtbares Video. */
    private static final String KINO_PREP_JS =
            "(function(){" + FIND_MEDIA + "var v=pkm();if(!v||v.tagName!=='VIDEO')return '';"
            + "var r=v.getBoundingClientRect();if(r.width<120||r.height<70)return '';"
            + "window.__pkWas=!v.paused;"
            + "return JSON.stringify({x:r.left,y:r.top,w:r.width,h:r.height,iw:window.innerWidth});})()";

    /** Echtes Vollbild für den Player (mit seinen Bedienelementen), sonst fürs Video selbst. */
    private static final String KINO_JS =
            "(function(){" + FIND_MEDIA + "var v=pkm();if(!v||document.fullscreenElement)return;"
            + "var c=v.closest('#player-container-id,.html5-video-player,[class*=player i],[id*=player i]')||v;"
            + "var go=function(e){return (e.requestFullscreen||e.webkitRequestFullscreen).call(e)};"
            + "var after=function(){if(window.__pkWas&&v.paused)v.play();};"
            + "try{go(c).then(after).catch(function(){try{go(v).then(after).catch(function(){})}catch(x){}});}"
            + "catch(e){try{go(v)}catch(x){}}})();";

    /** Seite glaubt immer, sichtbar zu sein → Ton läuft im Hintergrund und in anderen Tabs weiter. */
    private static final String VISIBLE_JS =
            "(function(){if(window.__pkv)return;window.__pkv=1;try{"
            + "Object.defineProperty(document,'hidden',{get:function(){return false}});"
            + "Object.defineProperty(document,'visibilityState',{get:function(){return 'visible'}});"
            + "Object.defineProperty(document,'webkitHidden',{get:function(){return false}});}catch(e){}"
            + "var s=function(e){e.stopImmediatePropagation()};"
            + "window.addEventListener('visibilitychange',s,true);"
            + "document.addEventListener('visibilitychange',s,true);"
            + "window.addEventListener('webkitvisibilitychange',s,true);})();";

    /**
     * Kopierschutz (Netflix & Co.): Seiten fragen nach Einstellungen, die es nur im PC-Browser gibt
     * (z. B. dauerhafte Lizenzen, besondere Sicherheitsstufen). Klappt die Anfrage nicht, fragt
     * Park-Kino noch einmal mit dem, was Android kann – statt gleich mit einer Fehlerseite abzubrechen.
     */
    static final String EME_JS =
            "(function(){var n=navigator;if(window.__pkeme||!n.requestMediaKeySystemAccess)return;window.__pkeme=1;"
            + "var o=n.requestMediaKeySystemAccess.bind(n);"
            + "function cp(x){var r={};for(var k in x)r[k]=x[k];return r}"
            + "function relax(cs,keep){return (cs||[]).map(function(c){var r=cp(c);"
            + "r.distinctiveIdentifier='optional';r.persistentState='optional';r.sessionTypes=['temporary'];"
            + "['videoCapabilities','audioCapabilities'].forEach(function(t){if(r[t])r[t]=r[t].map(function(v){"
            + "var w={contentType:v.contentType};if(keep&&v.robustness)w.robustness=v.robustness;return w})});"
            + "if(r.initDataTypes)r.initDataTypes=r.initDataTypes.filter(function(d){return d==='cenc'||d==='keyids'||d==='webm'});"
            + "if(r.initDataTypes&&!r.initDataTypes.length)delete r.initDataTypes;return r})}"
            + "n.requestMediaKeySystemAccess=function(ks,cs){return o(ks,cs).catch(function(e){"
            + "if(String(ks).indexOf('widevine')<0)throw e;window.__pkemeTry=(window.__pkemeTry||0)+1;"
            + "return o('com.widevine.alpha',relax(cs,true)).catch(function(){return o('com.widevine.alpha',relax(cs,false))})"
            + ".catch(function(){throw e})})};})();";

    /**
     * Klang-Kette für das laufende Video: Equalizer (Bass/Sprache/Höhen) + Lautstärke-Ausgleich.
     * Wird nur aufgebaut, wenn etwas eingeschaltet ist; danach ohne Neuladen umschaltbar.
     * Aufruf: AUDIO_JS + "(n,q)" mit n = Ausgleich 0/1, q = Klang 0–3.
     */
    static final String AUDIO_JS =
            "(function(n,q){" + FIND_MEDIA + "var v=pkm();if(!v)return;"
            + "if(v.__pkg===undefined){if(!n&&!q)return;"
            + "var u=v.currentSrc||'';if(u&&u.indexOf('blob:')!==0){try{"
            + "if(new URL(u,location.href).origin!==location.origin&&!v.crossOrigin)return;}catch(e){return}}"
            + "try{var C=window.__pkac||(window.__pkac=new AudioContext());var s=C.createMediaElementSource(v);"
            + "var lo=C.createBiquadFilter();lo.type='lowshelf';lo.frequency.value=120;"
            + "var mi=C.createBiquadFilter();mi.type='peaking';mi.frequency.value=2500;mi.Q.value=0.9;"
            + "var hi=C.createBiquadFilter();hi.type='highshelf';hi.frequency.value=6000;"
            + "var c=C.createDynamicsCompressor();var g=C.createGain();"
            + "s.connect(lo);lo.connect(mi);mi.connect(hi);hi.connect(c);c.connect(g);g.connect(C.destination);"
            + "v.__pkg={lo:lo,mi:mi,hi:hi,c:c,g:g};}catch(e){v.__pkg=false;return}}"
            + "var k=v.__pkg;if(!k)return;var C=window.__pkac;if(C&&C.state==='suspended')C.resume();"
            + "var E=[[0,0,0],[-5,6,2],[8,0,-1],[-1,1,7]][q]||[0,0,0];"
            + "k.lo.gain.value=E[0];k.mi.gain.value=E[1];k.hi.gain.value=E[2];"
            + "if(n){k.c.threshold.value=-30;k.c.knee.value=20;k.c.ratio.value=6;k.c.attack.value=0.01;"
            + "k.c.release.value=0.25;k.g.gain.value=1.7}"
            + "else{k.c.threshold.value=0;k.c.knee.value=0;k.c.ratio.value=1;k.g.gain.value=1}})";

    /** Größere, gut lesbare Untertitel (YouTube, Netflix & Co., normale Videos). Aufruf: + "(stufe)". */
    static final String CAPTION_JS =
            "(function(z){var e=document.getElementById('pkcap');if(!z){if(e)e.remove();return}"
            + "var f=z==1?'5vh':'6.5vh';"
            + "var css='.ytp-caption-segment,.ytm-caption-segment,.captions-text span{font-size:'+f+'!important;"
            + "line-height:1.3!important;background:rgba(0,0,0,.82)!important;color:#fff!important}'"
            + "+'.player-timedtext-text-container span,[class*=subtitle] span,[class*=caption] span[style]{font-size:'+f+'!important}'"
            + "+'video::cue{font-size:'+f+';background:rgba(0,0,0,.8)}';"
            + "if(!e){e=document.createElement('style');e.id='pkcap';(document.head||document.documentElement).appendChild(e)}"
            + "if(e.textContent!==css)e.textContent=css;})";

    /** Nur noch zum Zurücksetzen des früheren Datensparmodus (YouTube 480p). Aufruf: + "(false)". */
    static final String DATA_SAVER_JS =
            "(function(on){var p=document.getElementById('movie_player');"
            + "try{if(on){var n=Date.now();localStorage.setItem('yt-player-quality',JSON.stringify({data:"
            + "JSON.stringify({quality:480,previousQuality:480}),expiration:n+2592e6,creation:n}))}"
            + "else localStorage.removeItem('yt-player-quality')}catch(e){}"
            + "if(!p||!p.getAvailableQualityLevels)return;try{"
            + "if(!on){if(window.__pkds){window.__pkds=0;if(p.setPlaybackQualityRange)p.setPlaybackQualityRange('auto','auto')}return}"
            + "var a=p.getAvailableQualityLevels()||[],c=p.getPlaybackQuality?p.getPlaybackQuality():'';"
            + "if(['large','medium','small','tiny'].indexOf(c)>=0)return;"
            + "var t=a.indexOf('large')>=0?'large':a.indexOf('medium')>=0?'medium':null;if(!t)return;"
            + "window.__pkds=1;if(p.setPlaybackQualityRange)p.setPlaybackQualityRange(t,t);"
            + "if(p.setPlaybackQuality)p.setPlaybackQuality(t)}catch(e){}})";

    /** Kopiergeschützte Dienste: dort keinen Ausgleich (würde stumm schalten). */
    private static final String[] DRM_HOSTS = {"netflix.", "primevideo.", "amazon.", "disneyplus.",
            "spotify.", "joyn.", "rtl.", "wowtv.", "sky."};

    static final int MAX_TABS = 4;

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
    private WebView web;                       // aktueller Tab
    private final List<WebView> tabs = new ArrayList<>();
    // Sperrbild (Cockpit)
    private FrameLayout lockOverlay;
    private TextView lockTitle, lockKicker, lockPos, lockDur, lockModel, lockPark, lockWarn, lockPlace, lockPhoneText;
    private View lockMedia, lockIdle, lockStrip, lockWarnBox, lockParkPill, lockPhone;
    private android.widget.ImageView lockPhoneIcon;
    private AmbientGlow lockAmbient;
    private boolean lockPending;
    private int lockPhoneColor;
    /** Gebündelt neu zeichnen: viele Meldungen kurz hintereinander → ein Durchgang. */
    private final Runnable lockUpdate = () -> {
        lockPending = false;
        if (this.locked) updateLockScreen();
    };
    /** Solange gesperrt: einmal pro Sekunde Fahrzeit, Ø-Tempo … nachziehen. */
    private final Runnable lockClock = new Runnable() {
        @Override
        public void run() {
            if (!locked || lockOverlay == null) return;
            updateLockScreen();
            handler.postDelayed(this, 1000);
        }
    };
    private FrameLayout lockThumbBox;
    private android.widget.ImageView lockThumb, lockBadge;
    private String lockThumbKey;
    private EqBars lockEq;
    private MeterBar lockProgress, lockFuel;
    private final TextView[] bigLabel = new TextView[2], bigValue = new TextView[2];
    private final View[] bigBox = new View[2];
    private final TextView[] cellLabel = new TextView[4], cellValue = new TextView[4];
    private final View[] cell = new View[4], cellDiv = new View[4];
    private CarData carData = new CarData(null, null);
    private SpeedRing lockRing;
    private View loadBar;                      // Neon-Ladebalken oben
    private TextView hud;                      // eigene Hinweise im Neon-Stil
    private float density = 1f;
    private final Runnable hideHud = new Runnable() {
        @Override
        public void run() {
            if (hud == null) return;
            hud.animate().alpha(0f).translationY(-8 * density).setDuration(220)
                    .withEndAction(() -> { if (hud != null) hud.setVisibility(View.GONE); }).start();
        }
    };
    private int speedKmh = -1;
    private String speedSource = "";
    private CarKeyboard keyboard;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private String mobileUa;

    private View welcome;                      // Startbildschirm "Kino entsperren"
    private TextView welcomeInfo;
    private Rect stableArea;
    private boolean locked;
    private String speedInfo = "";

    // Zustand des laufenden Videos (vom Sekunden-Takt gefüllt)
    private boolean hasMedia, mediaPlaying, pausedByLock;
    private double mediaPos, mediaDur;
    private String mediaCover;                 // Titelbild der Seite (https), falls vorhanden
    private String mediaKey, seekKey;
    private final NightDelay nightDelay = new NightDelay();
    private long lastResumeSave, lastCaptionAt;
    private double lastResumePos = -1;
    private String captionUrl;
    private float appliedSpeed = 1f;
    private boolean appliedDark;
    private String lastHistUrl, lastHistTitle;
    private String kinoKey;          // für dieses Video wurde der Kino-Modus schon einmal geöffnet

    // 3.0: Anruf-Pause, Weitermachen, Warteschlange, Parkuhr, Datenzähler
    private final android.media.AudioManager audio;
    private boolean pausedByCall;
    private boolean resumePending;            // beim Verbinden: da weitermachen, wo Ton lief
    private long resumeUntil, lastResumeTry;
    private boolean endedHandled;
    private String playedUrl;                 // Seite, auf der zuletzt wirklich etwas lief
    private long parkWarnedFor;               // Parkuhr-Ende, für das schon gewarnt wurde
    private String audioState = "";           // zuletzt gesetzte Klang-Einstellung

    // SponsorBlock: Abschnitte des aktuellen YouTube-Videos
    private String sponsorKey;
    private List<double[]> sponsorSegs = new ArrayList<>();
    private int sponsorSkipped = -1;

    // Schlaf-Timer
    private long sleepAt;
    private int sleepChoice;
    private final Runnable sleep = this::onSleepTimer;

    private void onSleepTimer() {
        sleepAt = 0;
        sleepChoice = 0;
        for (WebView w : tabs) w.evaluateJavascript(PAUSE_JS, null);
        toast("Schlaf-Timer: Wiedergabe angehalten", CarToast.LENGTH_LONG);
        stateChanged();
    }

    /** Sekunden-Takt: Werbung überspringen, Video-Zustand lesen, Hintergrund-Ton sichern. */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            boolean busy = hasMedia;
            if (web != null) {
                String u = web.getUrl();
                boolean yt = u != null && u.contains("youtube.");
                busy |= yt;
                if (prefs.adSkip() && yt) js(AD_SKIP_JS);
                final WebView w = web;
                web.evaluateJavascript(MEDIA_JS, r -> { if (w == web) onMediaState(r); });
            }
            applyAutoNight();
            checkCall();
            checkParkTimer();
            // Leistung: nur bei Video/YouTube jede Sekunde nachsehen, sonst alle 2,5 s
            handler.postDelayed(this, busy ? 1000 : 2500);
        }
    };

    public BrowserSurface(CarContext carContext) {
        this.carContext = carContext;
        this.prefs = new Prefs(carContext);
        this.audio = carContext.getSystemService(android.media.AudioManager.class);
        MirrorManager.get().setListener(this);
        Playback.get(carContext).setControls(this);
        resumePending = prefs.autoResume() && prefs.playingAtExit();
        resumeUntil = SystemClock.uptimeMillis() + 60_000;
        handler.postDelayed(tick, 1000);
    }

    public void setStateListener(StateListener l) { stateListener = l; }

    private void stateChanged() {
        try {
            if (stateListener != null) stateListener.onStateChanged();
        } catch (Exception ignored) {   // Verbindung zum Auto gerade weg
        }
    }

    /** Meldung im Auto – als Neon-Hinweis auf der Fläche, sonst als normale Auto-Meldung. */
    private void toast(String text, int length) {
        if (showHud(text, length == CarToast.LENGTH_LONG ? 3500 : 2000)) return;
        try {
            CarToast.makeText(carContext, text, length).show();
        } catch (Exception ignored) { }
    }

    /** Glas-Pille oben in der Mitte, gleitet rein und blendet von selbst aus. */
    boolean showHud(String text, long ms) {
        if (hud == null || carSurface == null || presentation == null || mirroring()) return false;
        hud.setText(text);
        hud.animate().cancel();
        if (hud.getVisibility() != View.VISIBLE) {
            hud.setAlpha(0f);
            hud.setTranslationY(-10 * density);
            hud.setVisibility(View.VISIBLE);
        }
        hud.animate().alpha(1f).translationY(0f).setDuration(200).start();
        handler.removeCallbacks(hideHud);
        handler.postDelayed(hideHud, ms);
        return true;
    }

    /** Ladefortschritt der Seite als dünne Neon-Linie. */
    private void showProgress(int p) {
        if (loadBar == null) return;
        loadBar.animate().cancel();
        if (p < 100) {
            if (loadBar.getAlpha() < 0.01f) loadBar.setScaleX(0.02f);
            loadBar.setAlpha(1f);
            loadBar.animate().scaleX(Math.max(0.05f, p / 100f)).setDuration(220).start();
        } else if (loadBar.getAlpha() > 0f) {
            loadBar.animate().scaleX(1f).setDuration(150).withEndAction(() ->
                    loadBar.animate().alpha(0f).setDuration(350).start()).start();
        }
    }

    public Prefs prefs() { return prefs; }

    void setCarData(CarData d) { if (d != null) carData = d; }

    /** Neue Werte vom Auto (Tank, Kilometerstand …) – im Sperrbild sofort zeigen. */
    void carDataChanged() {
        requestLockUpdate();
    }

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
        if (root == null) return;
        if (prefs.fullscreen() || customView != null) {   // Vollbild / Kino: ganze Fläche nutzen
            root.setPadding(0, 0, 0, 0);
            return;
        }
        if (stableArea == null || stableArea.isEmpty()) return;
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
        presentation = new Presentation(carContext, display.getDisplay(),
                android.R.style.Theme_Material_NoActionBar_Fullscreen);
        presentation.getWindow().setFlags(
                android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
        if (root == null) buildViews(presentation.getContext());
        presentation.setContentView(root);
        presentation.show();
    }

    private void buildViews(Context ctx) {
        density = ctx.getResources().getDisplayMetrics().density;
        root = new FrameLayout(ctx);
        root.setBackgroundColor(Color.BLACK);

        keyboard = new CarKeyboard(ctx, new CarKeyboard.Sink() {
            @Override public void onText(String t) { insertText(t); }
            @Override public void onBackspace() { js(BACKSPACE_JS); }
            @Override public void onEnter() { js(ENTER_JS); hideKeyboard(); }
            @Override public void onHide() { hideKeyboard(); }
        });
        keyboard.setVisibility(View.GONE);
        root.addView(keyboard, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 100, Gravity.BOTTOM));

        loadBar = new View(ctx);
        android.graphics.drawable.GradientDrawable lb = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF22D3EE, NEON_VIOLET, NEON_PINK});
        loadBar.setBackground(lb);
        loadBar.setPivotX(0f);
        loadBar.setScaleX(0f);
        loadBar.setAlpha(0f);
        root.addView(loadBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(2, (int) (3 * density)), Gravity.TOP));

        if (prefs.welcome()) buildWelcome(ctx);
        buildLockScreen(ctx);
        buildHud(ctx);

        // Tabs vom letzten Mal wiederherstellen
        List<String> saved = prefs.tabs();
        if (saved.isEmpty()) saved.add(prefs.lastUrl() != null ? prefs.lastUrl() : HOME);
        for (String u : saved) {
            if (tabs.size() >= MAX_TABS) break;
            addTab(u == null || u.isEmpty() ? HOME : u, false);   // erst beim Öffnen laden
        }
        appliedDark = effectiveDark();
        selectTab(Math.max(0, Math.min(tabs.size() - 1, prefs.tabIndex())));
    }

    private void buildHud(Context ctx) {
        float d = density;
        hud = label(ctx, 15, Color.WHITE, true);
        hud.setPadding((int) (20 * d), (int) (10 * d), (int) (20 * d), (int) (10 * d));
        hud.setMaxLines(2);
        android.graphics.drawable.GradientDrawable hb = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{0xF21E1447, 0xF2301760});
        hb.setCornerRadius(24 * d);
        hb.setStroke(Math.max(1, (int) d), 0x80C4B5FD);
        hud.setBackground(hb);
        hud.setElevation(12 * d);
        hud.setVisibility(View.GONE);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hp.topMargin = (int) (16 * d);
        root.addView(hud, hp);   // ganz oben – auch über dem Sperrbild lesbar
    }

    /** Nachthimmel wie im Logo (dunkler beim Fahren, damit nichts blendet). */
    static android.graphics.drawable.GradientDrawable sky(boolean dim) {
        return new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                dim ? new int[]{0xFF04050E, 0xFF120A28, 0xFF22092B} : new int[]{0xFF0B1440, 0xFF3A1670, 0xFF7B1E7A});
    }

    private static TextView label(Context ctx, int sp, int color, boolean bold) {
        TextView t = new TextView(ctx);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sp);     // fest: große Handy-Schrift sprengt sonst das Layout
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    // ---------------- Design "Neon Glass" ----------------

    static final int NEON_PINK = 0xFFFF2E63, NEON_VIOLET = 0xFF8B5CF6, NEON_BLUE = 0xFF3B82F6;

    /** Nachthimmel mit farbigem Leuchten (Pink oben links, Blau unten rechts). */
    static android.graphics.drawable.Drawable neonSky(boolean dim) {
        android.graphics.drawable.GradientDrawable base = sky(dim);
        android.graphics.drawable.GradientDrawable g1 = new android.graphics.drawable.GradientDrawable();
        g1.setGradientType(android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT);
        g1.setGradientCenter(0.1f, 0.05f);
        g1.setGradientRadius(520f);
        g1.setColors(new int[]{dim ? 0x33FF2E63 : 0x66FF2E63, 0x00FF2E63});
        android.graphics.drawable.GradientDrawable g2 = new android.graphics.drawable.GradientDrawable();
        g2.setGradientType(android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT);
        g2.setGradientCenter(0.95f, 1.0f);
        g2.setGradientRadius(560f);
        g2.setColors(new int[]{dim ? 0x333B82F6 : 0x553B82F6, 0x003B82F6});
        return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{base, g1, g2});
    }

    /** Glas-Fläche: halbtransparent mit feinem hellem Rand. */
    static android.graphics.drawable.GradientDrawable glass(float d, float radiusDp) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{0x2EFFFFFF, 0x12FFFFFF});
        g.setCornerRadius(radiusDp * d);
        g.setStroke(Math.max(1, (int) d), 0x33FFFFFF);
        return g;
    }

    static int darker(int c, float f) {
        return Color.argb(Color.alpha(c), (int) (Color.red(c) * f), (int) (Color.green(c) * f), (int) (Color.blue(c) * f));
    }

    /** App-Kachel: echtes Seiten-Symbol (sobald geladen) bzw. Buchstabe in der Markenfarbe, Name darunter. */
    private View appTile(Context ctx, float d, int sizeDp, String name, int color, String url, Runnable open) {
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        final android.widget.ImageView icon = new android.widget.ImageView(ctx);
        icon.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        android.graphics.Bitmap real = SiteIcons.cached(ctx, url);
        icon.setImageBitmap(SiteIcons.tile(name, color, real));
        if (real == null) {
            SiteIcons.fetch(ctx, url, () -> {
                android.graphics.Bitmap now = SiteIcons.cached(ctx, url);
                if (now != null) icon.setImageBitmap(SiteIcons.tile(name, color, now));
            });
        }
        final float corner = 30f / SiteIcons.SIZE;
        icon.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                int in = Math.round(v.getWidth() * 4f / SiteIcons.SIZE);
                o.setRoundRect(in, in, v.getWidth() - in, v.getHeight() - in, v.getWidth() * corner);
            }
        });
        icon.setElevation(6 * d);
        int size = (int) (sizeDp * d);
        col.addView(icon, new LinearLayout.LayoutParams(size, size));
        TextView t = label(ctx, sizeDp < 64 ? 11 : 13, 0xFFE9E6FF, false);
        t.setText(name);
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(0, (int) (5 * d), 0, 0);
        col.addView(t, new LinearLayout.LayoutParams(size + (int) (16 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
        col.setClickable(true);
        col.setOnClickListener(v -> {
            v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(80).withEndAction(() ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(80).start()).start();
            open.run();
        });
        return col;
    }

    static int blend(int a, int b, float f) {
        return Color.argb(255, (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * f),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
    }

    /** Die Kacheln im Kino-Home: erst Favoriten, dann die beliebtesten Dienste (max. 8). */
    private List<Object[]> homeTiles() {
        List<Object[]> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Prefs.Fav f : prefs.favorites()) {
            if (out.size() >= 3) break;
            if (seen.add(f.url)) out.add(new Object[]{f.title, 0xFFF59E0B, f.url, null});
        }
        String[] pick = {"YouTube", "Twitch", "Netflix", "Prime Video", "Disney+", "DAZN", "ARD", "ZDF", "Spotify", "Joyn"};
        for (String n : pick) {
            if (out.size() >= 8) break;
            for (Services.Service sv : Services.ALL) {
                if (sv.name.equals(n) && seen.add(sv.url)) out.add(new Object[]{sv.name, sv.color, sv.url, sv.desktop});
            }
        }
        return out;
    }

    /** Hintergrund des Kino-Homes: tiefes Nachtblau mit Neon-Leuchten (wie die Autokino-Grafik). */
    static android.graphics.drawable.Drawable homeSky(boolean dim) {
        android.graphics.drawable.GradientDrawable base = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                dim ? new int[]{0xFF04040C, 0xFF0A0719, 0xFF12081C} : new int[]{0xFF080A22, 0xFF120C34, 0xFF1F0C34});
        android.graphics.drawable.GradientDrawable g1 = new android.graphics.drawable.GradientDrawable();
        g1.setGradientType(android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT);
        g1.setGradientCenter(0.18f, 0.0f);
        g1.setGradientRadius(560f);
        g1.setColors(new int[]{dim ? 0x26FF2E63 : 0x47FF2E63, 0x00FF2E63});
        android.graphics.drawable.GradientDrawable g2 = new android.graphics.drawable.GradientDrawable();
        g2.setGradientType(android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT);
        g2.setGradientCenter(1.0f, 1.0f);
        g2.setGradientRadius(600f);
        g2.setColors(new int[]{dim ? 0x223B82F6 : 0x403B82F6, 0x003B82F6});
        return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{base, g1, g2});
    }

    /** "Guten Morgen" … "Gute Nacht" nach Uhrzeit. */
    static String greeting(int hour) {
        if (hour >= 5 && hour < 11) return "Guten Morgen";
        if (hour >= 11 && hour < 14) return "Mahlzeit";
        if (hour >= 14 && hour < 18) return "Schönen Nachmittag";
        if (hour >= 18 && hour < 23) return "Guten Abend";
        return "Gute Nacht";
    }

    /** Runde Ecken für Bilder und Karten. */
    private static void round(View v, float radius) {
        v.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline o) {
                o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        v.setClipToOutline(true);
    }

    /** Kleine Beschriftung in Großbuchstaben mit Abstand ("WEITERSCHAUEN"). */
    private static TextView kicker(Context ctx, String s, int color) {
        TextView k = label(ctx, 11, color, true);
        k.setText(s);
        k.setLetterSpacing(0.16f);
        k.setGravity(Gravity.START);
        k.setMaxLines(1);
        return k;
    }

    /** Bild zum Weiterschauen: YouTube-Vorschau bzw. gemerktes Titelbild der Seite. */
    private void loadHeroImage(Context ctx, String url, android.widget.ImageView into, Runnable loaded) {
        android.graphics.Bitmap b = SiteIcons.thumb(ctx, url);
        if (b == null) {
            String cover = prefs.lastCoverFor(url);
            if (cover != null) {
                b = SiteIcons.cover(ctx, cover);
                if (b == null) {
                    SiteIcons.fetchCover(ctx, cover, () -> {
                        android.graphics.Bitmap now = SiteIcons.cover(ctx, cover);
                        if (now != null) { into.setImageBitmap(now); loaded.run(); }
                    });
                }
            } else {
                SiteIcons.fetchThumb(ctx, url, () -> {
                    android.graphics.Bitmap now = SiteIcons.thumb(ctx, url);
                    if (now != null) { into.setImageBitmap(now); loaded.run(); }
                });
            }
        }
        if (b != null) {
            into.setImageBitmap(b);
            loaded.run();
        }
    }

    /**
     * Kino-Home: großes Titelbild zum Weiterschauen, rechts die letzte Fahrt und was du zuletzt gesehen
     * hast, unten die Apps – erscheint beim Öffnen im Auto.
     */
    private void buildWelcome(Context ctx) {
        float d = ctx.getResources().getDisplayMetrics().density;
        boolean dim = effectiveDark() && prefs.autoNight();
        FitFrame frame = new FitFrame(ctx, 480, 640);     // passt sich jedem Autodisplay an
        frame.setBackground(homeSky(dim));
        frame.setClickable(true);                 // Tipps gehen nicht an die Seite dahinter
        LinearLayout w = new LinearLayout(ctx);
        w.setOrientation(LinearLayout.VERTICAL);
        w.setPadding((int) (22 * d), (int) (14 * d), (int) (22 * d), (int) (8 * d));
        frame.addView(w);

        // ---- Kopfzeile: Logo + Gruß, rechts Status und Uhr
        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageView logo = new android.widget.ImageView(ctx);
        logo.setImageResource(R.mipmap.ic_launcher);
        top.addView(logo, new LinearLayout.LayoutParams((int) (36 * d), (int) (36 * d)));
        LinearLayout hi = new LinearLayout(ctx);
        hi.setOrientation(LinearLayout.VERTICAL);
        hi.setPadding((int) (10 * d), 0, 0, 0);
        TextView greet = label(ctx, 19, Color.WHITE, false);
        greet.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        greet.setText(greeting(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)));
        greet.setGravity(Gravity.START);
        greet.setIncludeFontPadding(false);
        hi.addView(greet);
        TextView brand = kicker(ctx, "PARK·KINO  5", 0xFFB9B4DA);
        brand.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10);
        brand.setLetterSpacing(0.3f);
        brand.setPadding(0, (int) (3 * d), 0, 0);
        hi.addView(brand);
        top.addView(hi, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        welcomeInfo = label(ctx, 12, 0xFFE9E6FF, true);
        welcomeInfo.setPadding((int) (12 * d), (int) (6 * d), (int) (14 * d), (int) (6 * d));
        welcomeInfo.setBackground(glass(d, 16));
        welcomeInfo.setCompoundDrawablePadding((int) (7 * d));
        top.addView(welcomeInfo);
        TextClock clock = new TextClock(ctx);
        clock.setFormat24Hour("HH:mm");
        clock.setFormat12Hour("HH:mm");
        clock.setTextColor(Color.WHITE);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24);
        clock.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        clock.setFontFeatureSettings("tnum");
        clock.setIncludeFontPadding(false);
        clock.setPadding((int) (14 * d), 0, 0, 0);
        top.addView(clock);
        w.addView(top);

        // ---- Mitte: Titelbild | letzte Fahrt + zuletzt gesehen
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bp.topMargin = (int) (12 * d);
        w.addView(body, bp);

        String last = prefs.lastUrl();
        String lastTitle = null;
        if (last != null) {
            for (Prefs.Fav h : prefs.history()) {
                if (last.equals(h.url)) { lastTitle = h.title; break; }
            }
        }
        final boolean resume = last != null && lastTitle != null;
        View hero = buildHero(ctx, d, dim, resume ? last : null, lastTitle);
        body.addView(hero, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.62f));

        LinearLayout side = new LinearLayout(ctx);
        side.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.38f);
        sp.leftMargin = (int) (14 * d);
        body.addView(side, sp);
        CarData.Trip trip = CarData.Trip.fromJson(prefs.lastTrip());
        if (trip != null) side.addView(tripCard(ctx, d, trip));
        List<Prefs.Fav> recent = new ArrayList<>();
        for (Prefs.Fav h : prefs.history()) {
            if (h.url.equals(last) || h.title == null || h.title.trim().isEmpty()) continue;
            boolean dup = false;
            for (Prefs.Fav r : recent) dup |= r.url.equals(h.url);
            if (!dup) recent.add(h);
            if (recent.size() >= (trip != null ? 2 : 4)) break;
        }
        if (!recent.isEmpty()) {
            TextView rk = kicker(ctx, "ZULETZT GESEHEN", 0xFFC4B5FD);
            rk.setPadding((int) (2 * d), trip != null ? (int) (14 * d) : 0, 0, (int) (8 * d));
            side.addView(rk);
            for (Prefs.Fav h : recent) {
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                rp.bottomMargin = (int) (8 * d);
                side.addView(recentRow(ctx, d, h), rp);
            }
        } else if (trip == null) {
            side.addView(tipCard(ctx, d));
        }

        // ---- Unten: die Apps in einer Reihe
        TextView ak = kicker(ctx, "APPS", 0xFFC4B5FD);
        ak.setPadding((int) (2 * d), (int) (12 * d), 0, (int) (6 * d));
        w.addView(ak);
        LinearLayout grid = new LinearLayout(ctx);
        grid.setOrientation(LinearLayout.HORIZONTAL);
        grid.setGravity(Gravity.CENTER_VERTICAL);
        w.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        List<Object[]> tiles = homeTiles();
        for (final Object[] t : tiles) {
            grid.addView(appTile(ctx, d, 54, (String) t[0], (Integer) t[1], (String) t[2],
                    () -> open((String) t[2], (Boolean) t[3])),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        TextView hint = label(ctx, 11, 0xFF8F8AB3, false);
        hint.setText("🔒  Bild nur im Stand – beim Fahren läuft der Ton weiter   ·   ⋮ = Menü");
        hint.setPadding(0, (int) (8 * d), 0, 0);
        w.addView(hint);

        // Auftritt: Titelbild blendet weich ein, die Apps gleiten nacheinander herein
        frame.post(() -> {
            hero.setAlpha(0f);
            hero.setScaleX(0.97f);
            hero.setScaleY(0.97f);
            hero.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(380)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
            side.setAlpha(0f);
            side.setTranslationX(16 * d);
            side.animate().alpha(1f).translationX(0f).setStartDelay(120).setDuration(340)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
            for (int i = 0; i < grid.getChildCount(); i++) {
                View v = grid.getChildAt(i);
                v.setAlpha(0f);
                v.setTranslationY(12 * d);
                v.animate().alpha(1f).translationY(0f).setStartDelay(180 + 45L * i).setDuration(260)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
            }
        });

        welcome = frame;
        updateWelcome();
        root.addView(frame, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** Das große Titelbild: Weiterschauen mit Fortschritt – oder die Autokino-Grafik, wenn noch nichts lief. */
    private View buildHero(Context ctx, float d, boolean dim, String url, String title) {
        FrameLayout hero = new FrameLayout(ctx);
        round(hero, 22 * d);
        hero.setElevation(14 * d);
        hero.setBackground(new CinemaArt(d, 0.74f, dim));       // Grafik, bis das Bild geladen ist
        final android.widget.ImageView img = new android.widget.ImageView(ctx);
        img.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        hero.addView(img, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        if (url != null) loadHeroImage(ctx, url, img, () -> { });

        // Abdunkeln links und unten, damit der Text immer lesbar ist
        View shade = new View(ctx);
        boolean art = url == null;                 // die Grafik ist schon dunkel genug – weniger abdunkeln
        shade.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                        art ? new int[]{0x99070616, 0x1A070616, 0x00070616} : new int[]{0xE6070616, 0x99070616, 0x00070616}),
                new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP,
                        art ? new int[]{0x99070616, 0x00070616, 0x00070616} : new int[]{0xD9070616, 0x00070616, 0x00070616})}));
        hero.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        // feiner heller Rand wie Glas
        View rim = new View(ctx);
        android.graphics.drawable.GradientDrawable rb = new android.graphics.drawable.GradientDrawable();
        rb.setCornerRadius(22 * d);
        rb.setStroke(Math.max(1, (int) d), 0x2EFFFFFF);
        rim.setBackground(rb);
        hero.addView(rim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout txt = new LinearLayout(ctx);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.setPadding((int) (20 * d), (int) (16 * d), (int) (20 * d), (int) (18 * d));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        hero.addView(txt, tp);

        String key = url == null ? null : videoKey(url);
        double pos = key == null ? 0 : prefs.resumeTime(key), len = key == null ? 0 : prefs.resumeLength(key);
        boolean progress = pos > 15 && len > pos;
        String site = url == null ? null : siteName(url);

        TextView k = kicker(ctx, url != null ? "WEITERSCHAUEN" + (site != null ? "  ·  " + site.toUpperCase(java.util.Locale.GERMANY) : "")
                : "AUTOKINO", 0xFFFFB3C7);
        txt.addView(k);
        TextView t = label(ctx, 21, Color.WHITE, true);
        t.setText(url != null ? title : "Bereit für den Film?");
        t.setGravity(Gravity.START);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setLineSpacing(2 * d, 1f);
        t.setPadding(0, (int) (6 * d), (int) (24 * d), 0);
        t.setShadowLayer(6 * d, 0, 1 * d, 0x99000000);
        txt.addView(t);
        TextView meta = label(ctx, 13, 0xFFD6D2F0, false);
        meta.setGravity(Gravity.START);
        meta.setMaxLines(1);
        meta.setPadding(0, (int) (6 * d), 0, 0);
        meta.setText(url == null ? "Unten eine App wählen – oder über ⋮ suchen."
                : progress ? "Weiter bei " + mediaTime(pos) + "  ·  noch " + remaining(len - pos)
                : "Da, wo du aufgehört hast.");
        txt.addView(meta);
        if (progress) {
            MeterBar bar = new MeterBar(ctx, 1);
            bar.set((float) (pos / len), NEON_PINK, NEON_VIOLET);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (200 * d), (int) (4 * d));
            lp.topMargin = (int) (10 * d);
            txt.addView(bar, lp);
        }
        TextView go = label(ctx, 14, 0xFF140C2E, true);
        go.setText(url != null ? "▶   Weiter" : "▶   Kino öffnen");
        go.setPadding((int) (18 * d), (int) (9 * d), (int) (22 * d), (int) (9 * d));
        android.graphics.drawable.GradientDrawable gb = new android.graphics.drawable.GradientDrawable();
        gb.setColor(Color.WHITE);
        gb.setCornerRadius(100 * d);
        go.setBackground(gb);
        go.setElevation(4 * d);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        gp.topMargin = (int) (14 * d);
        txt.addView(go, gp);

        hero.setClickable(true);
        hero.setOnClickListener(v -> hideWelcome());      // der letzte Tab ist schon geladen
        return hero;
    }

    /** "1 Std. 05 Min." / "32 Min." */
    static String remaining(double sec) {
        long m = Math.max(1, Math.round(sec / 60));
        return m >= 60 ? String.format(java.util.Locale.GERMANY, "%d Std. %02d Min.", m / 60, m % 60) : m + " Min.";
    }

    /** Karte "Letzte Fahrt": Strecke groß, darunter Dauer, Ø und Spitze. */
    private View tripCard(Context ctx, float d, CarData.Trip t) {
        LinearLayout c = new LinearLayout(ctx);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding((int) (16 * d), (int) (13 * d), (int) (16 * d), (int) (14 * d));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{0x3322D3EE, 0x1A8B5CF6});
        bg.setCornerRadius(20 * d);
        bg.setStroke(Math.max(1, (int) d), 0x4D22D3EE);
        c.setBackground(bg);
        c.addView(kicker(ctx, "LETZTE FAHRT · " + t.when(System.currentTimeMillis()).toUpperCase(java.util.Locale.GERMANY),
                0xFF7DE3F4));
        TextView km = label(ctx, 30, Color.WHITE, false);
        km.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        km.setGravity(Gravity.START);
        km.setText(withUnit(CarData.km(t.km), 0.5f, MUTED));
        km.setPadding(0, (int) (4 * d), 0, (int) (2 * d));
        c.addView(km);
        TextView m = label(ctx, 12, 0xFFC9C5E6, false);
        m.setGravity(Gravity.START);
        m.setMaxLines(1);
        m.setText(CarData.duration(t.durationMs) + "   ·   Ø " + (t.avgKmh() > 0 ? t.avgKmh() : "–")
                + "   ·   max " + (t.maxKmh > 0 ? t.maxKmh + " km/h" : "–"));
        c.addView(m);
        return c;
    }

    /** Eine Zeile "Zuletzt gesehen": kleines Bild bzw. Logo, Titel und Dienst. */
    private View recentRow(Context ctx, float d, Prefs.Fav h) {
        LinearLayout r = new LinearLayout(ctx);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding((int) (6 * d), (int) (6 * d), (int) (10 * d), (int) (6 * d));
        r.setBackground(glass(d, 14));
        final android.widget.ImageView img = new android.widget.ImageView(ctx);
        img.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        round(img, 9 * d);
        String site = siteName(h.url);
        int color = 0xFF8B5CF6;
        for (Services.Service s : Services.ALL) {
            if (s.name.equals(site)) color = s.color;
        }
        final int tileColor = color;
        android.graphics.Bitmap tb = SiteIcons.thumb(ctx, h.url);
        if (tb != null) {
            img.setImageBitmap(tb);
        } else {
            img.setImageBitmap(SiteIcons.tile(site == null ? "?" : site, tileColor, SiteIcons.cached(ctx, h.url)));
            img.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            android.graphics.drawable.GradientDrawable ib = new android.graphics.drawable.GradientDrawable();
            ib.setColor(darker(tileColor, 0.45f));
            img.setBackground(ib);
            SiteIcons.fetchThumb(ctx, h.url, () -> {
                android.graphics.Bitmap now = SiteIcons.thumb(ctx, h.url);
                if (now != null) {
                    img.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                    img.setImageBitmap(now);
                }
            });
        }
        r.addView(img, new LinearLayout.LayoutParams((int) (68 * d), (int) (40 * d)));
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (10 * d), 0, 0, 0);
        TextView t = label(ctx, 13, Color.WHITE, true);
        t.setGravity(Gravity.START);
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setText(h.title);
        col.addView(t);
        TextView s = label(ctx, 11, 0xFFA9A4CC, false);
        s.setGravity(Gravity.START);
        s.setMaxLines(1);
        s.setText(site == null ? "" : site);
        s.setPadding(0, (int) (2 * d), 0, 0);
        col.addView(s);
        r.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.setClickable(true);
        r.setOnClickListener(v -> open(h.url, null));
        return r;
    }

    /** Ohne Fahrt und Verlauf: kurzer Tipp statt leerer Fläche. */
    private View tipCard(Context ctx, float d) {
        LinearLayout c = new LinearLayout(ctx);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding((int) (16 * d), (int) (14 * d), (int) (16 * d), (int) (14 * d));
        c.setBackground(glass(d, 20));
        c.addView(kicker(ctx, "SO GEHT'S", 0xFFC4B5FD));
        TextView t = label(ctx, 13, 0xFFE2DEFA, false);
        t.setGravity(Gravity.START);
        t.setMaxLines(6);
        t.setLineSpacing(3 * d, 1f);
        t.setText("Im Stand läuft das Bild, beim Fahren nur der Ton.\n\n⋮ öffnet das Menü: Apps, Suche, "
                + "Warteschlange, Parkuhr und mehr.");
        t.setPadding(0, (int) (8 * d), 0, 0);
        c.addView(t);
        return c;
    }

    private void updateWelcome() {
        if (welcomeInfo == null) return;
        String park = ParkTimer.text(carContext);
        boolean resuming = prefs.lastUrl() != null && prefs.playingAtExit() && prefs.autoResume();
        welcomeInfo.setText(park != null ? "Parkuhr " + park : resuming ? "geht gleich weiter" : "Im Stand · Bild an");
        int dot = park != null ? 0xFFFBBF24 : resuming ? 0xFFC4B5FD : 0xFF34D399;
        if (!Integer.valueOf(dot).equals(welcomeInfo.getTag())) {
            welcomeInfo.setTag(dot);
            float d = welcomeInfo.getResources().getDisplayMetrics().density;
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            g.setColor(dot);
            g.setSize((int) (8 * d), (int) (8 * d));
            welcomeInfo.setCompoundDrawablesRelativeWithIntrinsicBounds(g, null, null, null);
        }
    }

    public boolean welcomeVisible() { return welcome != null; }

    /** Startbildschirm weg (mit kurzem Ausblenden). */
    public void hideWelcome() {
        final View w = welcome;
        if (w == null) return;
        welcome = null;
        welcomeInfo = null;
        w.setClickable(false);
        w.animate().alpha(0f).setDuration(250).withEndAction(() -> {
            if (root != null) root.removeView(w);
        }).start();
        stateChanged();
    }

    // ---------------- Sperrbild "Cockpit" ----------------

    static final int MUTED = 0xFF9A96B8, DIM = 0xFF6E6A8C;
    /** Reihenfolge der Werte in der unteren Leiste (was links groß steht, fehlt hier; höchstens vier). */
    private static final String[] STRIP_ORDER = {CarData.TRIP, CarData.TIME, CarData.AVG, CarData.TOP,
            CarData.HEADING, CarData.ALT, CarData.ODO};
    private static final java.util.Set<String> UNITS = new java.util.HashSet<>(
            java.util.Arrays.asList("km", "%", "km/h", "min", "h", "m"));

    /** Dunkles Cockpit mit leichtem Schimmer am unteren Rand. */
    static android.graphics.drawable.Drawable cockpitSky(float d) {
        android.graphics.drawable.GradientDrawable base = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF05060D, 0xFF080916, 0xFF0D0C1F});
        android.graphics.drawable.GradientDrawable floor = new android.graphics.drawable.GradientDrawable();
        floor.setGradientType(android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT);
        floor.setGradientCenter(0.5f, 1.08f);
        floor.setGradientRadius(430 * d);
        floor.setColors(new int[]{0x2E6366F1, 0x006366F1});
        return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{base, floor});
    }

    /** "412 km" → Zahl groß, Einheit kleiner und gedämpft. */
    static CharSequence withUnit(String v, float scale, int unitColor) {
        int sp = v == null ? -1 : v.lastIndexOf(' ');
        if (sp <= 0 || !UNITS.contains(v.substring(sp + 1))) return v;
        android.text.SpannableString s = new android.text.SpannableString(v);
        s.setSpan(new android.text.style.RelativeSizeSpan(scale), sp, v.length(), 0);
        s.setSpan(new android.text.style.ForegroundColorSpan(unitColor), sp, v.length(), 0);
        return s;
    }

    /** Sekunden als 4:05 bzw. 1:02:03. */
    static String mediaTime(double sec) {
        long s = Math.max(0, Math.round(sec));
        return s >= 3600 ? String.format(java.util.Locale.GERMANY, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(java.util.Locale.GERMANY, "%d:%02d", s / 60, s % 60);
    }

    /** Name des Dienstes zur Adresse (YouTube, Netflix …) – sonst die Domain. */
    static String siteName(String url) {
        if (url == null) return null;
        if (Radio.isRadio(url)) return "Radio";
        if (Podcasts.isPodcast(url)) return "Podcast";
        String k = SiteIcons.key(url);
        if (k == null) return null;
        for (Services.Service s : Services.ALL) {
            if (k.equals(SiteIcons.key(s.url))) return s.name;
        }
        return k;
    }

    /** Text fürs Sperrbild – feste Größe (dp), damit große Handy-Schrift das Layout nicht sprengt. */
    private static TextView text(Context ctx, float size, int color, String face) {
        TextView t = new TextView(ctx);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        t.setTypeface(android.graphics.Typeface.create(face, android.graphics.Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        t.setMaxLines(1);
        return t;
    }

    /** Kleine Pille mit Symbol – für Fahrmodus und Parkuhr in der Kopfzeile. */
    private LinearLayout pill(Context ctx, float d, int icon, int color, TextView label) {
        LinearLayout p = new LinearLayout(ctx);
        p.setOrientation(LinearLayout.HORIZONTAL);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setPadding((int) (10 * d), (int) (6 * d), (int) (12 * d), (int) (6 * d));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(100 * d);
        bg.setColor((color & 0x00FFFFFF) | 0x1A000000);
        bg.setStroke(Math.max(1, (int) d), (color & 0x00FFFFFF) | 0x47000000);
        p.setBackground(bg);
        android.widget.ImageView ic = new android.widget.ImageView(ctx);
        ic.setImageResource(icon);
        ic.setColorFilter(color);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams((int) (14 * d), (int) (14 * d));
        ip.rightMargin = (int) (6 * d);
        p.addView(ic, ip);
        label.setTextColor(blend(color, Color.WHITE, 0.55f));
        p.addView(label);
        return p;
    }

    /**
     * Sperrbild während der Fahrt im Cockpit-Stil: oben Uhr und Status, in der Mitte links das Auto
     * (Tank, Reichweite …), mittig der Tacho, rechts was gerade läuft – unten die Fahrtwerte.
     */
    private void buildLockScreen(Context ctx) {
        float d = ctx.getResources().getDisplayMetrics().density;
        lockOverlay = new FitFrame(ctx, 480, 640);         // passt sich jedem Autodisplay an
        lockOverlay.setBackground(cockpitSky(d));
        lockOverlay.setClickable(false);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (22 * d), (int) (14 * d), (int) (22 * d), (int) (14 * d));
        lockAmbient = new AmbientGlow(ctx, 0.85f, 0.43f);   // Farbschein vom Titelbild hinter "Läuft gerade"
        lockOverlay.addView(lockAmbient, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        lockOverlay.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // Kopfzeile: Uhr und Datum – rechts Parkuhr und Fahrmodus
        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextClock clock = new TextClock(ctx);
        clock.setFormat24Hour("HH:mm");
        clock.setFormat12Hour("HH:mm");
        clock.setTextColor(Color.WHITE);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
        clock.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        clock.setFontFeatureSettings("tnum");
        clock.setIncludeFontPadding(false);
        top.addView(clock);
        TextClock date = new TextClock(ctx);
        date.setFormat24Hour("EEE, d. MMM");
        date.setFormat12Hour("EEE, d. MMM");
        date.setTextColor(MUTED);
        date.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        date.setIncludeFontPadding(false);
        date.setPadding((int) (10 * d), (int) (3 * d), 0, 0);
        top.addView(date);
        lockPlace = text(ctx, 13, MUTED, "sans-serif");          // " · Hamburg" – füllt den freien Platz
        lockPlace.setEllipsize(TextUtils.TruncateAt.END);
        lockPlace.setPadding((int) (8 * d), (int) (3 * d), (int) (10 * d), 0);
        top.addView(lockPlace, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout phone = new LinearLayout(ctx);
        phone.setOrientation(LinearLayout.HORIZONTAL);
        phone.setGravity(Gravity.CENTER_VERTICAL);
        lockPhoneIcon = new android.widget.ImageView(ctx);
        LinearLayout.LayoutParams pip = new LinearLayout.LayoutParams((int) (18 * d), (int) (18 * d));
        pip.rightMargin = (int) (4 * d);
        phone.addView(lockPhoneIcon, pip);
        lockPhoneText = text(ctx, 12, MUTED, "sans-serif-medium");
        lockPhoneText.setFontFeatureSettings("tnum");
        phone.addView(lockPhoneText);
        LinearLayout.LayoutParams php = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        php.rightMargin = (int) (12 * d);
        top.addView(phone, php);
        lockPhone = phone;
        lockPark = text(ctx, 12, Color.WHITE, "sans-serif-medium");
        lockParkPill = pill(ctx, d, R.drawable.ic_timer, 0xFFFBBF24, lockPark);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        pp.rightMargin = (int) (8 * d);
        top.addView(lockParkPill, pp);
        TextView state = text(ctx, 12, Color.WHITE, "sans-serif-medium");
        state.setText("Fahrmodus · nur Ton");
        top.addView(pill(ctx, d, R.drawable.ic_lock, 0xFF22D3EE, state));
        col.addView(top);

        // Mitte: Auto | Tacho | Läuft gerade
        LinearLayout mid = new LinearLayout(ctx);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        mp.topMargin = (int) (6 * d);
        mp.bottomMargin = (int) (10 * d);
        col.addView(mid, mp);

        LinearLayout left = new LinearLayout(ctx);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER_VERTICAL);
        mid.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.25f));
        lockModel = text(ctx, 12, MUTED, "sans-serif-medium");
        lockModel.setEllipsize(TextUtils.TruncateAt.END);
        lockModel.setPadding(0, 0, (int) (8 * d), (int) (14 * d));
        left.addView(lockModel);
        for (int i = 0; i < bigBox.length; i++) {
            LinearLayout box = new LinearLayout(ctx);
            box.setOrientation(LinearLayout.VERTICAL);
            bigLabel[i] = text(ctx, 12, MUTED, "sans-serif");
            box.addView(bigLabel[i]);
            bigValue[i] = text(ctx, 30, Color.WHITE, "sans-serif-light");
            bigValue[i].setFontFeatureSettings("tnum");
            bigValue[i].setPadding(0, (int) (4 * d), 0, 0);
            box.addView(bigValue[i]);
            if (i == 0) {
                lockFuel = new MeterBar(ctx, 10);
                LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams((int) (128 * d), (int) (6 * d));
                fp.topMargin = (int) (8 * d);
                box.addView(lockFuel, fp);
            }
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) bp.topMargin = (int) (18 * d);
            left.addView(box, bp);
            bigBox[i] = box;
        }

        lockRing = new SpeedRing(ctx);
        mid.addView(lockRing, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.45f));

        // Rechts: Vorschaubild, Titel, Fortschritt
        FrameLayout right = new FrameLayout(ctx);
        mid.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.30f));
        LinearLayout media = new LinearLayout(ctx);
        media.setOrientation(LinearLayout.VERTICAL);
        right.addView(media);
        lockMedia = media;
        LinearLayout kick = new LinearLayout(ctx);
        kick.setOrientation(LinearLayout.HORIZONTAL);
        kick.setGravity(Gravity.CENTER_VERTICAL);
        lockEq = new EqBars(ctx);
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams((int) (14 * d), (int) (12 * d));
        ep.rightMargin = (int) (8 * d);
        kick.addView(lockEq, ep);
        lockKicker = text(ctx, 12, 0xFFC4B5FD, "sans-serif-medium");
        lockKicker.setEllipsize(TextUtils.TruncateAt.END);
        kick.addView(lockKicker, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        media.addView(kick);
        FrameLayout thumbBox = new FrameLayout(ctx) {
            @Override
            protected void onMeasure(int w, int h) {
                int width = View.MeasureSpec.getSize(w);
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(width * 9 / 16, View.MeasureSpec.EXACTLY));
            }
        };
        final float tr = 14 * d;
        thumbBox.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), tr);
            }
        });
        thumbBox.setClipToOutline(true);
        thumbBox.setElevation(10 * d);
        lockThumbBox = thumbBox;
        lockThumb = new android.widget.ImageView(ctx);
        lockThumb.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        thumbBox.addView(lockThumb, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        lockBadge = new android.widget.ImageView(ctx);
        lockBadge.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        thumbBox.addView(lockBadge, new FrameLayout.LayoutParams((int) (52 * d), (int) (52 * d), Gravity.CENTER));
        LinearLayout.LayoutParams thp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        thp.topMargin = (int) (10 * d);
        media.addView(thumbBox, thp);
        lockTitle = text(ctx, 14, Color.WHITE, "sans-serif-medium");
        lockTitle.setMaxLines(2);
        lockTitle.setEllipsize(TextUtils.TruncateAt.END);
        lockTitle.setLineSpacing(2 * d, 1f);
        lockTitle.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
        media.addView(lockTitle);
        lockProgress = new MeterBar(ctx, 1);
        media.addView(lockProgress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (4 * d)));
        LinearLayout times = new LinearLayout(ctx);
        times.setOrientation(LinearLayout.HORIZONTAL);
        times.setPadding(0, (int) (6 * d), 0, 0);
        lockPos = text(ctx, 11, MUTED, "sans-serif");
        lockPos.setFontFeatureSettings("tnum");
        times.addView(lockPos);
        times.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
        lockDur = text(ctx, 11, MUTED, "sans-serif");
        lockDur.setFontFeatureSettings("tnum");
        times.addView(lockDur);
        media.addView(times);
        TextView hint = text(ctx, 11, DIM, "sans-serif");
        hint.setText("Antippen: Pause / Weiter");
        hint.setPadding(0, (int) (8 * d), 0, 0);
        media.addView(hint);

        // Nichts läuft: ruhiger Platzhalter
        LinearLayout idle = new LinearLayout(ctx);
        idle.setOrientation(LinearLayout.VERTICAL);
        android.widget.ImageView moon = new android.widget.ImageView(ctx);
        moon.setImageBitmap(NeonIcons.resBitmap(ctx, R.drawable.ic_moon, NeonIcons.INDIGO));
        idle.addView(moon, new LinearLayout.LayoutParams((int) (44 * d), (int) (44 * d)));
        TextView it = text(ctx, 15, Color.WHITE, "sans-serif-medium");
        it.setText("Gerade läuft nichts");
        it.setPadding(0, (int) (12 * d), 0, (int) (4 * d));
        idle.addView(it);
        TextView is = text(ctx, 12, MUTED, "sans-serif");
        is.setMaxLines(3);
        is.setLineSpacing(2 * d, 1f);
        is.setText("Im Stand Video, Radio oder Podcast starten – der Ton läuft beim Fahren weiter.");
        idle.addView(is);
        right.addView(idle);
        lockIdle = idle;

        // Unten: die Fahrtwerte in einer ruhigen Leiste – oder ein Hinweis
        LinearLayout strip = new LinearLayout(ctx);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPadding((int) (6 * d), (int) (10 * d), (int) (6 * d), (int) (10 * d));
        android.graphics.drawable.GradientDrawable sb = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x14FFFFFF, 0x08FFFFFF});
        sb.setCornerRadius(18 * d);
        sb.setStroke(Math.max(1, (int) d), 0x1AFFFFFF);
        strip.setBackground(sb);
        for (int i = 0; i < cell.length; i++) {
            if (i > 0) {
                View div = new View(ctx);
                div.setBackgroundColor(0x1FFFFFFF);
                strip.addView(div, new LinearLayout.LayoutParams(Math.max(1, (int) d), (int) (28 * d)));
                cellDiv[i] = div;
            }
            LinearLayout c = new LinearLayout(ctx);
            c.setOrientation(LinearLayout.VERTICAL);
            c.setGravity(Gravity.CENTER_HORIZONTAL);
            cellLabel[i] = text(ctx, 11, MUTED, "sans-serif");
            cellLabel[i].setGravity(Gravity.CENTER_HORIZONTAL);
            c.addView(cellLabel[i]);
            cellValue[i] = text(ctx, 18, Color.WHITE, "sans-serif-medium");
            cellValue[i].setFontFeatureSettings("tnum");
            cellValue[i].setPadding(0, (int) (4 * d), 0, 0);
            cellValue[i].setGravity(Gravity.CENTER_HORIZONTAL);
            c.addView(cellValue[i]);
            strip.addView(c, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            cell[i] = c;
        }
        col.addView(strip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        lockStrip = strip;

        LinearLayout warn = new LinearLayout(ctx);
        warn.setOrientation(LinearLayout.HORIZONTAL);
        warn.setGravity(Gravity.CENTER_VERTICAL);
        warn.setPadding((int) (14 * d), (int) (10 * d), (int) (16 * d), (int) (10 * d));
        android.graphics.drawable.GradientDrawable wb = new android.graphics.drawable.GradientDrawable();
        wb.setColor(0x1FFBBF24);
        wb.setStroke(Math.max(1, (int) d), 0x59FBBF24);
        wb.setCornerRadius(18 * d);
        warn.setBackground(wb);
        android.widget.ImageView wi = new android.widget.ImageView(ctx);
        wi.setImageResource(R.drawable.ic_warn);
        wi.setColorFilter(0xFFFBBF24);
        LinearLayout.LayoutParams wip = new LinearLayout.LayoutParams((int) (20 * d), (int) (20 * d));
        wip.rightMargin = (int) (12 * d);
        warn.addView(wi, wip);
        lockWarn = text(ctx, 13, 0xFFFDE68A, "sans-serif-medium");
        lockWarn.setMaxLines(3);
        lockWarn.setLineSpacing(2 * d, 1f);
        warn.addView(lockWarn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(warn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        lockWarnBox = warn;

        lockOverlay.setVisibility(locked ? View.VISIBLE : View.GONE);
        root.addView(lockOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        updateLockScreen();
    }

    /** Sperrbild bald neu zeichnen – mehrere Anlässe kurz hintereinander ergeben nur einen Durchgang. */
    private void requestLockUpdate() {
        if (!locked || lockOverlay == null || lockPending) return;
        lockPending = true;
        handler.postDelayed(lockUpdate, 100);
    }

    /** Text nur setzen, wenn er sich geändert hat – sonst misst Android das ganze Sperrbild neu aus. */
    private static void put(TextView t, CharSequence s) {
        if (s == null) s = "";
        if (!TextUtils.equals(t.getText(), s)) t.setText(s);
    }

    /** Wert mit kleiner Einheit ("412 km") – nur neu bauen, wenn sich der Wert geändert hat. */
    private static void putValue(TextView t, String v, float unitScale, int color) {
        if (v == null) v = "";
        if (!v.equals(t.getTag())) {
            t.setTag(v);
            t.setText(withUnit(v, unitScale, MUTED));
        }
        if (t.getCurrentTextColor() != color) t.setTextColor(color);
    }

    private void updateLockScreen() {
        if (lockTitle == null) return;
        // Läuft gerade
        String t = currentTitle();
        boolean media = hasMedia && t != null;
        lockMedia.setVisibility(media ? View.VISIBLE : View.GONE);
        lockIdle.setVisibility(media ? View.GONE : View.VISIBLE);
        lockEq.setPlaying(media && mediaPlaying && locked);
        if (media) {
            String url = currentUrl();
            String site = siteName(url);
            put(lockKicker, (mediaPlaying ? "Läuft" : "Pausiert") + (site == null ? "" : " · " + site));
            put(lockTitle, t);
            boolean timed = mediaDur > 0 && !Double.isInfinite(mediaDur) && !Double.isNaN(mediaDur);
            lockProgress.setVisibility(timed ? View.VISIBLE : View.INVISIBLE);
            if (timed) lockProgress.set((float) (mediaPos / mediaDur), 0xFF22D3EE, 0xFF8B5CF6, 0xFFFF2E63);
            put(lockPos, timed ? mediaTime(mediaPos) : Double.isInfinite(mediaDur) ? "Live" : "");
            put(lockDur, timed ? mediaTime(mediaDur) : "");
            updateLockThumb(url, site);
        } else if (lockThumbKey != null) {      // nichts läuft: Farbschein aus
            lockThumbKey = null;
            lockAmbient.setColor(0);
        }

        // Tacho
        lockRing.setSpeed(speedKmh, speedSource);
        lockRing.setPeak(carData.maxKmh);

        // Auto links groß (Tank, Reichweite …), der Rest unten in der Leiste
        List<CarData.Item> all = carData.items(20);
        CarData.Item[] big = new CarData.Item[bigBox.length];
        int nb = 0;
        for (String key : new String[]{CarData.FUEL, CarData.RANGE, CarData.TRIP, CarData.TIME}) {
            for (CarData.Item i : all) {
                if (nb < big.length && i.label.equals(key)) big[nb++] = i;
            }
        }
        List<CarData.Item> rest = new ArrayList<>();
        for (String key : STRIP_ORDER) {
            for (CarData.Item i : all) {
                if (!i.label.equals(key)) continue;
                boolean used = false;
                for (CarData.Item b : big) used |= b == i;
                if (!used && rest.size() < cell.length) rest.add(i);
            }
        }
        lockModel.setVisibility(carData.model != null ? View.VISIBLE : View.GONE);
        put(lockModel, carData.model);
        for (int k = 0; k < big.length; k++) {
            CarData.Item i = big[k];
            bigBox[k].setVisibility(i == null ? View.GONE : View.VISIBLE);
            if (i == null) continue;
            put(bigLabel[k], i.label);
            putValue(bigValue[k], i.value, 0.5f, i.color != 0 ? i.color : Color.WHITE);
        }
        boolean fuel = big[0] != null && big[0].label.equals(CarData.FUEL);
        lockFuel.setVisibility(fuel ? View.VISIBLE : View.GONE);
        if (fuel) {
            lockFuel.set(carData.fuelPct / 100f, big[0].color != 0 ? CarData.WARN
                    : carData.fuelPct < 25 ? 0xFFFBBF24 : 0xFF5EEAD4);
        }
        for (int k = 0; k < cell.length; k++) {
            boolean show = k < rest.size();
            cell[k].setVisibility(show ? View.VISIBLE : View.GONE);
            if (cellDiv[k] != null) cellDiv[k].setVisibility(show ? View.VISIBLE : View.GONE);
            if (!show) continue;
            CarData.Item i = rest.get(k);
            put(cellLabel[k], i.label);
            putValue(cellValue[k], i.value, 0.67f, i.color != 0 ? i.color : Color.WHITE);
        }

        // Hinweis (z. B. keine GPS-Daten) ersetzt die Leiste
        boolean warn = !speedInfo.isEmpty();
        lockWarnBox.setVisibility(warn ? View.VISIBLE : View.GONE);
        lockStrip.setVisibility(warn ? View.GONE : View.VISIBLE);
        put(lockWarn, speedInfo);

        // Kopfzeile: Ort, Handy-Akku, Parkuhr
        put(lockPlace, carData.place == null ? "" : "· " + carData.place);
        updateLockPhone();
        String park = ParkTimer.text(carContext);
        lockParkPill.setVisibility(park == null ? View.GONE : View.VISIBLE);
        put(lockPark, park == null ? "" : "Parkuhr · " + park);
    }

    /** Handy-Akku oben rechts: grün beim Laden, gelb/rot wenn knapp – und die Temperatur, wenn es heiß wird. */
    private void updateLockPhone() {
        carData.refreshPhone(SystemClock.elapsedRealtime());
        int pct = carData.phonePct;
        lockPhone.setVisibility(pct < 0 ? View.GONE : View.VISIBLE);
        if (pct < 0) return;
        float temp = carData.phoneTemp;
        boolean hot = !Float.isNaN(temp) && temp >= 40f;
        int color = hot && temp >= 45f ? CarData.WARN : hot ? 0xFFFBBF24
                : carData.phoneCharging ? 0xFF34D399
                : pct < 10 ? CarData.WARN : pct < 20 ? 0xFFFBBF24 : MUTED;
        int icon = carData.phoneCharging ? R.drawable.ic_battery_charging : R.drawable.ic_battery;
        if (!Integer.valueOf(icon).equals(lockPhoneIcon.getTag())) {
            lockPhoneIcon.setTag(icon);
            lockPhoneIcon.setImageResource(icon);
        }
        if (color != lockPhoneColor) {
            lockPhoneColor = color;
            lockPhoneIcon.setColorFilter(color);
            lockPhoneText.setTextColor(color);
        }
        put(lockPhoneText, pct + " %" + (hot ? " · " + Math.round(temp) + " °C" : ""));
    }

    /** Bild rechts: YouTube-Vorschau bzw. Titelbild der Seite, sonst das Logo der Seite auf ihrer Farbe. */
    private void updateLockThumb(String url, String site) {
        final Context ctx = lockThumb.getContext();
        String id = SiteIcons.youtubeId(url);
        final String cover = id == null ? mediaCover : null;
        final String key = id != null ? "yt:" + id : cover != null ? "img:" + cover
                : "site:" + (url == null ? "" : SiteIcons.key(url));
        if (key.equals(lockThumbKey)) return;
        lockThumbKey = key;
        int color = url == null ? NeonIcons.VIOLET : Radio.isRadio(url) ? NeonIcons.AMBER
                : Podcasts.isPodcast(url) ? NeonIcons.VIOLET : NeonIcons.colorFor(url);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{darker(color, 0.75f), darker(color, 0.3f)});
        lockThumbBox.setBackground(bg);
        lockThumb.setImageDrawable(null);
        lockAmbient.setColor(color);
        android.graphics.Bitmap tb = id != null ? SiteIcons.thumb(ctx, url)
                : cover != null ? SiteIcons.cover(ctx, cover) : null;
        if (tb != null) {
            lockThumb.setImageBitmap(tb);
            lockAmbient.setImage(tb);
            lockBadge.setVisibility(View.GONE);
            return;
        }
        lockBadge.setVisibility(View.VISIBLE);
        if (url != null && Radio.isRadio(url)) {
            lockBadge.setImageBitmap(NeonIcons.resBitmap(ctx, R.drawable.ic_radio, NeonIcons.AMBER));
        } else if (url != null && Podcasts.isPodcast(url)) {
            lockBadge.setImageBitmap(NeonIcons.resBitmap(ctx, R.drawable.ic_podcast, NeonIcons.VIOLET));
        } else {
            final String name = site == null ? "?" : site;
            android.graphics.Bitmap real = SiteIcons.cached(ctx, url);
            lockBadge.setImageBitmap(SiteIcons.tile(name, color, real));
            if (real == null && url != null) {
                SiteIcons.fetch(ctx, url, () -> {
                    android.graphics.Bitmap now = SiteIcons.cached(ctx, url);
                    if (now != null && key.equals(lockThumbKey) && lockBadge.getVisibility() == View.VISIBLE) {
                        lockBadge.setImageBitmap(SiteIcons.tile(name, color, now));
                    }
                });
            }
        }
        Runnable arrived = () -> {
            android.graphics.Bitmap now = id != null ? SiteIcons.thumb(ctx, url) : SiteIcons.cover(ctx, cover);
            if (now != null && key.equals(lockThumbKey)) {
                lockThumb.setImageBitmap(now);
                lockAmbient.setImage(now);
                lockBadge.setVisibility(View.GONE);
            }
        };
        if (id != null) SiteIcons.fetchThumb(ctx, url, arrived);
        else if (cover != null) SiteIcons.fetchCover(ctx, cover, arrived);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private WebView createWebView(Context ctx) {
        final WebView w = new WebView(ctx);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportMultipleWindows(false);
        s.setOffscreenPreRaster(true);     // Inhalte außerhalb des Bildes vorab zeichnen → flüssigeres Scrollen
        if (Build.VERSION.SDK_INT >= 33) s.setAlgorithmicDarkeningAllowed(effectiveDark());
        // "; wv" entfernen, damit Seiten wie im normalen Chrome-Browser ausgeliefert werden
        if (mobileUa == null) mobileUa = s.getUserAgentString().replace("; wv", "");
        s.setUserAgentString(prefs.desktop() ? DESKTOP_UA : mobileUa);
        // Schon vor den Skripten der Seite: Ton im Hintergrund + Kopierschutz-Hilfe (Netflix & Co.)
        try {
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(w, VISIBLE_JS + EME_JS,
                        java.util.Collections.singleton("*"));
            }
        } catch (Exception ignored) { }
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);

        w.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String scheme = request.getUrl().getScheme();
                // App-Links (intent://, vnd.youtube://, spotify:) ignorieren – im Browser bleiben
                return !("http".equals(scheme) || "https".equals(scheme));
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                if (view == web) hideKeyboard();
                view.evaluateJavascript(VISIBLE_JS, null);
                view.evaluateJavascript(EME_JS, null);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript("document.documentElement.style.zoom='" + (prefs.zoom() / 100f) + "';", null);
                view.evaluateJavascript(VISIBLE_JS, null);
                view.evaluateJavascript(EME_JS, null);
                view.evaluateJavascript(FOCUS_JS, null);
                if (prefs.dataSaver() && url != null && url.contains("youtube.")) {
                    // Datensparmodus gibt es nicht mehr: alte Einstellung einmal zurücksetzen
                    view.evaluateJavascript(DATA_SAVER_JS + "(false);", null);
                    prefs.dataSaver(false);
                }
                remember(view, url);
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                remember(view, url);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        android.webkit.WebResourceError error) {
                String u = request.getUrl().toString();
                if (!request.isForMainFrame()) return;
                if (u.startsWith(Radio.BASE)) Radio.load(view, u);
                else if (Podcasts.isPodcast(u)) Podcasts.load(view, u);
            }

            @Override
            public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                // Seite abgestürzt / vom System beendet: Tab neu aufbauen statt App-Absturz.
                // Sofort ersetzen, damit niemand mehr den toten Browser anspricht.
                recreateTab(view);
                return true;
            }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null || w != web) {
                    callback.onCustomViewHidden();
                    return;
                }
                customView = view;
                customViewCallback = callback;
                view.setBackgroundColor(Color.BLACK);
                root.addView(view, tabs.size(), new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                web.setVisibility(View.INVISIBLE);
                root.setPadding(0, 0, 0, 0);          // Video über die ganze Fläche, kein Rand
                js("document.documentElement.style.zoom='1';");
                hideKeyboard();
                stateChanged();                       // Leiste auf ⏯ ← ⋮ verkleinern
            }

            @Override
            public void onHideCustomView() {
                hideCustomView();
            }

            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (view == web) showProgress(newProgress);
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                String u = view.getUrl();
                if (u == null || !u.startsWith("http") || title == null) return;
                if (u.equals(lastHistUrl) && title.equals(lastHistTitle)) return;   // nichts Neues
                lastHistUrl = u;
                lastHistTitle = title;
                prefs.addHistory(title, persistUrl(u));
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

        w.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void focus(boolean f) {
                if (f) handler.post(() -> { if (w == web) showKeyboard(); });
            }
        }, "PK");
        return w;
    }

    private static String persistUrl(String url) {
        return Radio.persist(url);
    }

    private void load(WebView w, String url) {
        if (Radio.isRadio(url)) Radio.load(w, url);
        else if (Podcasts.isPodcast(url)) Podcasts.load(w, url);
        else w.loadUrl(url);
    }

    private void remember(WebView view, String url) {
        if (url == null) return;
        if (view == web && (url.startsWith("http"))) prefs.lastUrl(persistUrl(url));
        saveTabs();
    }

    private void saveTabs() {
        List<String> urls = new ArrayList<>();
        for (WebView w : tabs) {
            String u = urlOf(w);
            urls.add(u == null ? HOME : persistUrl(u));
        }
        prefs.tabs(urls, Math.max(0, tabs.indexOf(web)));
    }

    // ---------------- Tabs ----------------

    private WebView addTab(String url, boolean loadNow) {
        WebView w = createWebView(root.getContext());
        root.addView(w, tabs.size(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        w.setVisibility(View.GONE);
        tabs.add(w);
        if (loadNow) load(w, url);
        else w.setTag(url);          // Adresse merken, laden erst beim Öffnen
        return w;
    }

    /** Adresse eines Tabs, auch wenn er noch nicht geladen wurde. */
    private static String urlOf(WebView w) {
        String u = w.getUrl();
        if (u == null && w.getTag() instanceof String) u = (String) w.getTag();
        return u;
    }

    private void selectTab(int i) {
        if (i < 0 || i >= tabs.size()) return;
        hideCustomView();
        hideKeyboard();
        // bisheriger Tab ohne laufenden Ton: anhalten (spart Akku und Rechenzeit)
        if (web != null && web != tabs.get(i) && !mediaPlaying) web.onPause();
        web = tabs.get(i);
        if (web.getTag() instanceof String) {        // noch nicht geladener Tab
            String u = (String) web.getTag();
            web.setTag(null);
            load(web, u);
        }
        for (WebView w : tabs) {
            boolean cur = w == web;
            w.setVisibility(cur ? View.VISIBLE : View.GONE);
            w.getSettings().setOffscreenPreRaster(cur);    // GPU-Speicher nur für den sichtbaren Tab
            if (Build.VERSION.SDK_INT >= 26) {
                w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, !cur);
            }
        }
        web.onResume();
        web.requestFocus();
        hasMedia = mediaPlaying = false;
        audioState = "";          // Klang im neuen Tab einmal neu setzen
        saveTabs();
        stateChanged();
    }

    /** Nach Absturz der Seite: gleichen Tab mit neuer Browser-Instanz wieder öffnen. */
    private void recreateTab(WebView dead) {
        int i = tabs.indexOf(dead);
        if (i < 0 || root == null) return;
        String url = urlOf(dead);
        boolean cur = dead == web;
        if (cur) {
            hideCustomView();
            hideKeyboard();
        }
        root.removeView(dead);
        handler.post(() -> { try { dead.destroy(); } catch (Exception ignored) { } });
        WebView w = createWebView(root.getContext());
        root.addView(w, i, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tabs.set(i, w);
        w.setVisibility(View.GONE);
        if (cur) {
            web = null;
            w.setTag(url == null ? HOME : url);
            selectTab(i);
            toast("Seite neu geladen", CarToast.LENGTH_SHORT);
        } else {
            w.setTag(url == null ? HOME : url);
        }
    }

    public int tabCount() { return tabs.size(); }

    public int currentTab() { return tabs.indexOf(web); }

    public String tabTitle(int i) {
        WebView w = tabs.get(i);
        String t = w.getTitle();
        if (t != null && !t.isEmpty() && w.getTag() == null) return t;
        String u = urlOf(w);
        if (u == null) return "Neuer Tab";
        if (Radio.isRadio(u)) return "Radio";
        if (Podcasts.isPodcast(u)) return "Podcast";
        return u;
    }

    public String tabUrl(int i) { return urlOf(tabs.get(i)); }

    public void switchTab(int i) { selectTab(i); }

    /** Neuer Tab (max. 4); gibt false zurück, wenn schon alle belegt sind. */
    public boolean newTab(String url) {
        if (root == null || tabs.size() >= MAX_TABS) return false;
        addTab(url == null ? HOME : url, true);
        selectTab(tabs.size() - 1);
        return true;
    }

    public void closeTab(int i) {
        if (i < 0 || i >= tabs.size()) return;
        if (tabs.size() == 1) {            // letzter Tab: nur zurück auf die Startseite
            load(web, HOME);
            return;
        }
        boolean wasCurrent = tabs.get(i) == web;
        if (wasCurrent) {
            hideCustomView();
            hideKeyboard();
        }
        WebView w = tabs.remove(i);
        if (wasCurrent) web = null;        // geschlossenen Browser nicht mehr ansprechen
        root.removeView(w);
        w.stopLoading();
        w.destroy();
        selectTab(wasCurrent ? Math.max(0, Math.min(i, tabs.size() - 1)) : tabs.indexOf(web));
    }

    private void hideCustomView() {
        if (customView == null) return;
        root.removeView(customView);
        customView = null;
        try {
            if (customViewCallback != null) customViewCallback.onCustomViewHidden();
        } catch (Exception ignored) { }
        customViewCallback = null;
        if (web != null) web.setVisibility(View.VISIBLE);
        applyPadding();
        applyZoom();
        stateChanged();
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
        if (web != null && !keyboardVisible()) web.requestFocus();
        final long down = SystemClock.uptimeMillis();
        dispatch(down, down, MotionEvent.ACTION_DOWN, x, y);
        handler.postDelayed(() ->
                dispatch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y), 60);
    }

    private void touchHint() {
        toast("Am Handy in Park-Kino bei \"Touch\" auf \"Aktivieren\" tippen", CarToast.LENGTH_LONG);
    }

    private void dispatch(long downTime, long eventTime, int action, float x, float y) {
        if (root == null) return;
        MotionEvent ev = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        ev.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        root.dispatchTouchEvent(ev);
        ev.recycle();
    }

    // Wischen wird als echte Fingerbewegung an den Browser gegeben: Der scrollt dann selbst
    // (flüssig, mit Schwung, auch in seitlichen Reihen und inneren Listen).
    private boolean dragging;
    private float dragX, dragY, pendX, pendY;
    private long dragDown;
    private final Runnable endDrag = this::finishDrag;
    private final Runnable resetPend = () -> pendX = pendY = 0;

    public void scrollBy(float dx, float dy) {
        if (locked) return;
        if (mirroring()) {
            MirrorManager.get().scroll(dx, dy);
            return;
        }
        if (web == null || customView != null) return;
        float slop = 12 * web.getResources().getDisplayMetrics().density;
        if (!dragging) {
            pendX += dx;
            pendY += dy;
            if (Math.abs(pendX) < slop && Math.abs(pendY) < slop) {    // noch kein echtes Wischen
                handler.removeCallbacks(resetPend);
                handler.postDelayed(resetPend, 200);
                return;
            }
            startDrag();
            moveDrag(pendX, pendY);
            pendX = pendY = 0;
        } else {
            moveDrag(dx, dy);
        }
        handler.removeCallbacks(endDrag);
        handler.postDelayed(endDrag, 140);
    }

    private void startDrag() {
        dragging = true;
        dragX = (web.getLeft() + web.getRight()) / 2f;
        dragY = (web.getTop() + web.getBottom()) / 2f;
        dragDown = SystemClock.uptimeMillis();
        dispatch(dragDown, dragDown, MotionEvent.ACTION_DOWN, dragX, dragY);
    }

    private void moveDrag(float dx, float dy) {
        float nx = dragX - dx, ny = dragY - dy;
        // Finger würde den Browser verlassen → loslassen (mit Schwung) und neu ansetzen
        if (nx < web.getLeft() + 4 || nx > web.getRight() - 4
                || ny < web.getTop() + 4 || ny > web.getBottom() - 4) {
            finishDrag();
            startDrag();
            nx = dragX - dx;
            ny = dragY - dy;
        }
        dragX = nx;
        dragY = ny;
        dispatch(dragDown, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, dragX, dragY);
    }

    private void finishDrag() {
        handler.removeCallbacks(endDrag);
        if (!dragging) return;
        dragging = false;
        dispatch(dragDown, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, dragX, dragY);
    }

    public void fling(float vx, float vy) {
        if (locked) return;
        if (mirroring()) {
            MirrorManager.get().fling(vx, vy);
            return;
        }
        if (dragging) {       // der Browser berechnet den Schwung aus der Bewegung selbst
            finishDrag();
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
        if (welcome != null) {          // Zurück auf dem Startbildschirm = Kino öffnen
            hideWelcome();
            return;
        }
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
        hideWelcome();
        hideCustomView();
        if (desktop != null && desktop != prefs.desktop()) {
            prefs.desktop(desktop);
            for (WebView w : tabs) w.getSettings().setUserAgentString(desktop ? DESKTOP_UA : mobileUa);
        }
        load(web, url);
    }

    public void openRadio(String id) {
        open(Radio.SCHEME + id, null);
    }

    /** Eingabe aus der Suche: Adresse öffnen oder suchen (auf YouTube, sonst Google). */
    public void search(String input) {
        if (web == null) return;
        String q = input.trim();
        if (q.matches("^(https?://)?([\\w-]+\\.)+[a-zA-Z]{2,}(:\\d+)?(/\\S*)?$")) {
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

    public String currentTitle() {
        if (web == null) return null;
        String t = web.getTitle();
        return t == null || t.isEmpty() ? web.getUrl() : t;
    }

    /** Adresse zum Speichern (Favoriten/Verlauf), Radio als Kurzform. */
    public String currentPersistUrl() {
        String u = currentUrl();
        return u == null ? null : persistUrl(u);
    }

    // ---------------- Einstellungen ----------------

    public void setDesktop(boolean d) {
        prefs.desktop(d);
        if (web == null) return;
        for (WebView w : tabs) w.getSettings().setUserAgentString(d ? DESKTOP_UA : mobileUa);
        web.reload();
    }

    public void changeZoom(int delta) {
        int z = Math.max(50, Math.min(200, prefs.zoom() + delta));
        prefs.zoom(z);
        applyZoom();
    }

    private boolean effectiveDark() {
        if (prefs.autoNight()) {
            try { return carContext.isDarkMode(); } catch (Exception ignored) { }
        }
        return prefs.darkMode();
    }

    private void applyDark(boolean dark) {
        appliedDark = dark;
        if (Build.VERSION.SDK_INT >= 33) {
            for (WebView w : tabs) w.getSettings().setAlgorithmicDarkeningAllowed(dark);
        }
    }

    /**
     * Folgt Tag/Nacht des Autos (Licht an = dunkel), ohne die Seite neu zu laden – aber erst, wenn das
     * Auto eine Weile dabei bleibt. Die Licht-Automatik schaltet sonst bei jeder Brücke, jedem Tunnel
     * und jedem Schatten um, und die Seite würde ständig dunkel und wieder hell.
     */
    private void applyAutoNight() {
        if (!prefs.autoNight() || tabs.isEmpty()) return;
        boolean d = effectiveDark();
        if (nightDelay.settled(d, appliedDark, SystemClock.uptimeMillis())) applyDark(d);
    }

    /** Wartet ab, bis ein neuer Tag-/Nacht-Zustand lange genug anhält. Paketsichtbar für Tests. */
    static final class NightDelay {
        static final long TO_NIGHT_MS = 60_000, TO_DAY_MS = 20_000;
        private long since = -1;

        /** true, sobald {@code want} lange genug ununterbrochen anders ist als {@code current}. */
        boolean settled(boolean want, boolean current, long now) {
            if (want == current) {
                since = -1;
                return false;
            }
            if (since < 0) since = now;
            if (now - since < (want ? TO_NIGHT_MS : TO_DAY_MS)) return false;
            since = -1;
            return true;
        }
    }

    public void setDarkMode(boolean on) {
        prefs.darkMode(on);
        applyDark(effectiveDark());
        if (web != null) web.reload();
    }

    public void setAutoNight(boolean on) {
        prefs.autoNight(on);
        applyDark(effectiveDark());
        if (web != null) web.reload();
    }

    // ---------------- Tempo, Schlaf-Timer, Sponsoren ----------------

    public void setSpeed(float f) {
        prefs.speed(f);
        applySpeed(true);
    }

    private void applySpeed(boolean force) {
        float r = prefs.speed();
        if (!force && r == 1f && appliedSpeed == 1f) return;     // normales Tempo: Seite selbst entscheiden lassen
        appliedSpeed = r;
        if (web != null && !Radio.isRadio(web.getUrl())) {
            js("(function(){" + FIND_MEDIA + "var v=pkm();if(v&&isFinite(v.duration)&&v.duration>0"
                    + "&&v.playbackRate!=" + r + ")v.playbackRate=" + r + ";})();");
        }
    }

    /** Schlaf-Timer in Minuten, 0 = aus. */
    public void setSleepTimer(int minutes) {
        handler.removeCallbacks(sleep);
        sleepAt = 0;
        sleepChoice = minutes;
        if (minutes > 0) {
            sleepAt = SystemClock.elapsedRealtime() + minutes * 60_000L;
            handler.postDelayed(sleep, minutes * 60_000L);
        }
    }

    /** Zuletzt gewählte Timer-Stufe in Minuten, 0 = aus. */
    public int sleepChoice() { return sleepAt == 0 ? 0 : sleepChoice; }

    /** Restminuten des Schlaf-Timers, 0 = aus. */
    public int sleepMinutesLeft() {
        if (sleepAt == 0) return 0;
        return (int) Math.max(1, (sleepAt - SystemClock.elapsedRealtime() + 59_999) / 60_000);
    }

    private void checkSponsor(String key, boolean playing) {
        if (!prefs.sponsorSkip() || !key.startsWith("yt:")) return;
        if (!key.equals(sponsorKey)) {
            sponsorKey = key;
            sponsorSegs = new ArrayList<>();
            sponsorSkipped = -1;
            final String id = key.substring(3);
            new Thread(() -> {
                List<double[]> segs = SponsorBlock.fetch(id);
                handler.post(() -> { if (key.equals(sponsorKey)) sponsorSegs = segs; });
            }).start();
            return;
        }
        if (!playing) return;
        for (int i = 0; i < sponsorSegs.size(); i++) {
            double[] seg = sponsorSegs.get(i);
            if (mediaPos >= seg[0] && mediaPos < seg[1] - 1 && i != sponsorSkipped) {
                sponsorSkipped = i;
                seekTo((long) (seg[1] * 1000));
                toast("Werbeblock im Video übersprungen", CarToast.LENGTH_SHORT);
                return;
            }
        }
    }

    public void setNormalize(boolean on) {
        prefs.normalize(on);
        applyAudio(true);
    }

    public void setEq(int preset) {
        prefs.eq(preset);
        applyAudio(true);
    }

    /** Klang-Kette ans laufende Video anpassen (nicht bei kopiergeschützten Diensten: würde stumm). */
    private void applyAudio(boolean force) {
        if (web == null || isDrmHost(web.getUrl())) return;
        String st = (prefs.normalize() ? 1 : 0) + "," + prefs.eq();
        if (!force && st.equals(audioState) && "0,0".equals(st)) return;   // aus und unverändert: nichts tun
        audioState = st;
        js(AUDIO_JS + "(" + st + ");");
    }

    public void setCaptionSize(int size) {
        prefs.captionSize(size);
        js(CAPTION_JS + "(" + size + ");");
    }

    private void applyZoom() {
        js("document.documentElement.style.zoom='" + (prefs.zoom() / 100f) + "';");
    }

    private void js(String code) {
        if (web != null) web.evaluateJavascript(code, null);
    }

    // ---------------- Vollbild & Tastatur ----------------

    public void setFullscreen(boolean f) {
        prefs.fullscreen(f);
        applyPadding();
        stateChanged();
    }

    public boolean keyboardVisible() {
        return keyboard != null && keyboard.getVisibility() == View.VISIBLE;
    }

    public void toggleKeyboard() {
        if (keyboardVisible()) hideKeyboard(); else showKeyboard();
    }

    void showKeyboard() {
        if (keyboard == null || root == null || web == null || mirroring() || locked) return;
        int h = Math.max(200, (int) (root.getHeight() * 0.5f));
        FrameLayout.LayoutParams kp = (FrameLayout.LayoutParams) keyboard.getLayoutParams();
        kp.height = h;
        keyboard.setLayoutParams(kp);
        keyboard.setVisibility(View.VISIBLE);
        FrameLayout.LayoutParams wp = (FrameLayout.LayoutParams) web.getLayoutParams();
        wp.bottomMargin = h;
        web.setLayoutParams(wp);
        handler.postDelayed(() -> js("if(document.activeElement&&document.activeElement.scrollIntoView)"
                + "document.activeElement.scrollIntoView({block:'center'});"), 150);
    }

    void hideKeyboard() {
        if (keyboard == null || keyboard.getVisibility() != View.VISIBLE) return;
        keyboard.setVisibility(View.GONE);
        if (web == null) return;
        FrameLayout.LayoutParams wp = (FrameLayout.LayoutParams) web.getLayoutParams();
        wp.bottomMargin = 0;
        web.setLayoutParams(wp);
    }

    private void insertText(String t) {
        String q = JSONObject.quote(t);
        js("(function(t){var e=document.activeElement;if(!e)return;"
                + "if(document.execCommand('insertText',false,t))return;"
                + "if('value' in e){var s=e.selectionStart,n=e.selectionEnd;if(s==null){s=n=e.value.length;}"
                + "e.value=e.value.slice(0,s)+t+e.value.slice(n);e.selectionStart=e.selectionEnd=s+t.length;"
                + "e.dispatchEvent(new Event('input',{bubbles:true}));}})(" + q + ");");
    }

    // ---------------- Kino-Modus (Video groß) ----------------

    public boolean inKino() { return customView != null; }

    /**
     * Öffnet das Vollbild des Players. Browser lassen Vollbild nur nach einer echten Berührung zu –
     * deshalb tippt Park-Kino einmal kurz aufs Video und schaltet direkt danach um.
     */
    public void enterKino() {
        hideWelcome();
        if (web == null || customView != null || locked || mirroring()) return;
        final WebView w = web;
        w.evaluateJavascript(KINO_PREP_JS, r -> {
            if (w != web || customView != null) return;
            JSONObject o = null;
            try {
                Object v = new JSONTokener(r).nextValue();
                if (v instanceof String && !((String) v).isEmpty()) o = new JSONObject((String) v);
            } catch (Exception ignored) { }
            if (o == null || o.optDouble("iw", 0) <= 0) {
                toast("Kein Video zum Vergrößern gefunden", CarToast.LENGTH_SHORT);
                return;
            }
            float scale = w.getWidth() / (float) o.optDouble("iw");
            float x = w.getLeft() + (float) (o.optDouble("x") + o.optDouble("w") / 2) * scale;
            float y = w.getTop() + (float) (o.optDouble("y") + o.optDouble("h") / 2) * scale;
            x = Math.max(w.getLeft() + 2, Math.min(w.getRight() - 2, x));
            y = Math.max(w.getTop() + 2, Math.min(w.getBottom() - 2, y));
            final long down = SystemClock.uptimeMillis();
            dispatch(down, down, MotionEvent.ACTION_DOWN, x, y);
            final float fx = x, fy = y;
            handler.postDelayed(() -> {
                dispatch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, fx, fy);
                handler.postDelayed(() -> { if (w == web) js(KINO_JS); }, 60);
            }, 50);
        });
    }

    // ---------------- Video / Ton ----------------

    public boolean hasMedia() { return hasMedia; }

    public boolean isPlaying() { return mediaPlaying; }

    @Override public void playPause() { js(TOGGLE_JS); pollSoon(); }
    @Override public void play() { js(PLAY_JS); pollSoon(); }
    @Override public void pause() { js(PAUSE_JS); pollSoon(); }
    @Override public void next() { js(NEXT_JS); pollSoon(); }
    @Override public void prev() { js(PREV_JS); pollSoon(); }

    @Override
    public void seekTo(long ms) {
        js("(function(){" + FIND_MEDIA + "var v=pkm();if(v)v.currentTime=" + (ms / 1000.0) + ";})();");
    }

    /** Spult um sec Sekunden vor (positiv) oder zurück (negativ). */
    public void seek(int sec) {
        js("(function(){" + FIND_MEDIA + "var v=pkm();if(v)v.currentTime=Math.max(0,v.currentTime+(" + sec + "));})();");
        pollSoon();
    }

    private void pollSoon() {
        handler.postDelayed(() -> {
            if (web == null) return;
            final WebView w = web;
            web.evaluateJavascript(MEDIA_JS, r -> { if (w == web) onMediaState(r); });
        }, 250);
    }

    /** Eindeutiger Schlüssel eines Videos fürs Weiterschauen (YouTube: Video-ID). */
    private static String videoKey(String url) {
        if (url == null || Radio.isRadio(url)) return null;
        try {
            Uri u = Uri.parse(url);
            String host = u.getHost() == null ? "" : u.getHost();
            if (host.contains("youtube.")) {
                String v = u.getQueryParameter("v");
                if (v != null) return "yt:" + v;
                List<String> seg = u.getPathSegments();
                if (seg.size() >= 2 && ("shorts".equals(seg.get(0)) || "live".equals(seg.get(0)))) return null;
            } else if (host.equals("youtu.be") && !u.getPathSegments().isEmpty()) {
                return "yt:" + u.getPathSegments().get(0);
            }
            String s = url;
            int h = s.indexOf('#');
            return h >= 0 ? s.substring(0, h) : s;
        } catch (Exception e) {
            return null;
        }
    }

    private void onMediaState(String result) {
        JSONObject o = null;
        try {
            Object v = new JSONTokener(result).nextValue();
            if (v instanceof String && !((String) v).isEmpty()) o = new JSONObject((String) v);
        } catch (Exception ignored) { }

        boolean has = o != null;
        boolean playing = has && o.optBoolean("p");
        boolean started = playing && !mediaPlaying;
        mediaPos = has ? o.optDouble("t", 0) : 0;
        mediaDur = has ? o.optDouble("d", 0) : 0;
        String cover = has ? o.optString("i", "") : "";
        mediaCover = cover.startsWith("https://") ? cover : null;
        if (mediaCover != null && web != null && web.getUrl() != null) prefs.lastCover(web.getUrl(), mediaCover);
        if (has != hasMedia || playing != mediaPlaying) {
            if (playing != mediaPlaying && !pausedByCall && !pausedByLock) prefs.playingAtExit(playing);
            hasMedia = has;
            mediaPlaying = playing;
            stateChanged();          // Knöpfe ▶/❚❚ in der Leiste umschalten
        }
        requestLockUpdate();
        Playback.get(carContext).update(has, playing, currentTitle(), mediaPos, mediaDur);
        if (!has) return;
        applySpeed(false);

        String url = web.getUrl();
        applyAudio(false);
        if (prefs.captionSize() > 0 && o.optBoolean("v")) {
            long nowC = SystemClock.uptimeMillis();
            if (url == null || !url.equals(captionUrl) || nowC - lastCaptionAt > 5000) {
                captionUrl = url;
                lastCaptionAt = nowC;
                js(CAPTION_JS + "(" + prefs.captionSize() + ");");
            }
        }

        // Ende des Videos → nächstes aus der Warteschlange
        if (playing) playedUrl = url;
        boolean ended = o.optBoolean("e");
        if (ended && !endedHandled && url != null && url.equals(playedUrl)) {
            endedHandled = true;
            if (playNextInQueue(url)) return;
        } else if (!ended) {
            endedHandled = false;
        }

        // Beim Verbinden mit dem Auto: weiterspielen, wo zuletzt Ton lief
        if (resumePending) {
            long now = SystemClock.uptimeMillis();
            if (playing || now > resumeUntil || (locked && prefs.pauseOnDrive())) {
                resumePending = false;
            } else if (now - lastResumeTry > 2000) {
                lastResumeTry = now;
                js(PLAY_JS);
            }
        }

        // Weiterschauen: gespeicherte Stelle einmal anspringen, dann regelmäßig merken
        // Läuft hier etwas, pausieren die anderen Tabs (kein doppelter Ton)
        if (playing && tabs.size() > 1) {
            for (WebView w : tabs) if (w != web) w.evaluateJavascript(PAUSE_JS, null);
        }

        String key = videoKey(url);
        // Kino automatisch: neues Video startet → groß machen (einmal je Video; wer zurückgeht, bleibt klein)
        if (started && prefs.autoKino() && o.optBoolean("v") && customView == null && !locked && welcome == null
                && !mirroring() && !(key != null && key.equals(kinoKey))) {
            kinoKey = key;
            handler.postDelayed(this::enterKino, 400);
        }
        if (key == null || o.optBoolean("a")) return;                    // Live/Radio oder Werbung läuft
        checkSponsor(key, playing);
        if (mediaDur < 60) return;                                       // kurze Clips nicht merken
        if (!key.equals(mediaKey)) {
            mediaKey = key;
            double t = prefs.resumeTime(key);
            if (t > 15 && t < mediaDur - 20 && mediaPos < t - 10 && !key.equals(seekKey)) {
                seekKey = key;
                seekTo((long) ((t - 3) * 1000));
                int m = (int) (t / 60), sec = (int) (t % 60);
                toast(String.format(java.util.Locale.GERMANY, "Weiter bei %d:%02d", m, sec), CarToast.LENGTH_SHORT);
                lastResumeSave = SystemClock.uptimeMillis() + 5000;   // Stelle nicht gleich wieder überschreiben
                return;
            }
        }
        long now = SystemClock.uptimeMillis();
        boolean due = playing ? now - lastResumeSave > 15_000                 // beim Schauen alle 15 s
                : now > lastResumeSave && Math.abs(mediaPos - lastResumePos) > 1;   // pausiert: einmal sofort
        if (due) {
            lastResumeSave = now;
            lastResumePos = mediaPos;
            prefs.resumeTime(key, mediaPos > mediaDur - 30 ? 0 : mediaPos);   // fertig geschaut → vergessen
            prefs.resumeLength(key, mediaDur);
        }
    }

    private static boolean isDrmHost(String url) {
        if (url == null) return false;
        for (String h : DRM_HOSTS) if (url.contains(h)) return true;
        return false;
    }

    // ---------------- Warteschlange, Anrufe, Parkuhr ----------------

    /** Spielt den nächsten Eintrag der Warteschlange; false = Warteschlange leer. */
    private boolean playNextInQueue(String currentUrl) {
        String cur = currentUrl == null ? null : persistUrl(currentUrl);
        if (cur != null) prefs.removeQueue(cur);
        for (Prefs.Fav f : prefs.queue()) {
            if (f.url.equals(cur)) continue;
            prefs.removeQueue(f.url);
            open(f.url, null);
            toast("Weiter mit: " + f.title, CarToast.LENGTH_LONG);
            return true;
        }
        return false;
    }

    /** Anruf (auch WhatsApp & Co.): anhalten und danach weiterspielen. */
    private void checkCall() {
        if (audio == null) return;
        int m = audio.getMode();
        boolean call = m == android.media.AudioManager.MODE_IN_CALL
                || m == android.media.AudioManager.MODE_IN_COMMUNICATION
                || m == android.media.AudioManager.MODE_RINGTONE;
        if (call && mediaPlaying && !pausedByCall && prefs.callPause()) {
            pausedByCall = true;
            pause();
        } else if (!call && pausedByCall) {
            pausedByCall = false;
            handler.postDelayed(() -> { if (!pausedByLock) play(); }, 1500);   // Ton erst nach dem Auflegen
        }
    }

    /** Parkuhr: im Auto 10 Minuten vorher und beim Ablauf melden. */
    private void checkParkTimer() {
        if (welcome != null) updateWelcome();
        if (ParkTimer.left(carContext) == 0) return;          // aus oder lange abgelaufen
        long end = prefs.parkEnd();
        long left = end - System.currentTimeMillis();
        if (left <= ParkTimer.WARN_MIN * 60_000L && left > 0 && parkWarnedFor != end) {
            parkWarnedFor = end;
            toast("Parkuhr: noch " + ((left + 59_999) / 60_000) + " Minuten", CarToast.LENGTH_LONG);
        } else if (left <= 0 && parkWarnedFor != -end) {
            parkWarnedFor = -end;
            toast("Parkzeit abgelaufen", CarToast.LENGTH_LONG);
        }
    }

    // ---------------- Fahrsperre ----------------

    public void setLocked(boolean l) {
        if (locked == l) return;
        locked = l;
        if (l) hideKeyboard();
        handler.removeCallbacks(lockClock);
        if (lockOverlay != null) {
            updateLockScreen();
            if (l) handler.postDelayed(lockClock, 1000);
            lockOverlay.setVisibility(l ? View.VISIBLE : View.GONE);
            if (l && lockOverlay.isAttachedToWindow()) {        // sanft einblenden
                lockOverlay.setAlpha(0f);
                lockOverlay.animate().alpha(1f).setDuration(280).start();
            }
        }
        if (l && prefs.pauseOnDrive() && mediaPlaying) {
            pausedByLock = true;
            pause();
        } else if (!l && pausedByLock) {
            pausedByLock = false;
            play();
        }
        route(); // beim Fahren auch das Spiegelbild ausblenden
    }

    /** Hinweis im Sperrbild (z. B. "Warte auf GPS …"). */
    public void setSpeedInfo(String info) {
        speedInfo = info == null ? "" : info;
        if (locked) updateLockScreen();
    }

    /** Aktuelle Geschwindigkeit – groß im Sperrbild. */
    public void setSpeed(int kmh, String source) {
        speedKmh = kmh;
        speedSource = source == null ? "" : source;
        if (locked && lockRing != null) {          // nur der Tacho – der Rest folgt im Sekundentakt
            lockRing.setSpeed(kmh, speedSource);
            lockRing.setPeak(carData.maxKmh);
        }
    }

    // ---------------- Aufräumen ----------------

    public void release() {
        handler.removeCallbacksAndMessages(null);
        sleepAt = 0;
        // Nur aufräumen, was noch uns gehört – eine neue Verbindung zum Auto kann schon übernommen haben
        if (MirrorManager.get().removeListener(this)) MirrorManager.get().hide();
        Playback.get(carContext).release(this);
        for (WebView w : tabs) {
            w.stopLoading();
            w.destroy();
        }
        tabs.clear();
        web = null;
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
