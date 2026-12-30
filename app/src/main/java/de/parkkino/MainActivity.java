package de.parkkino;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.provider.Settings;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.List;

import rikka.shizuku.Shizuku;

/** Handy-Bildschirm: Freischaltung für Android Auto, Berechtigungen, Anleitung. */
public class MainActivity extends Activity {

    private static final String VENDING = "com.android.vending";
    private static final int REQ_SHIZUKU = 42;
    private static final int REQ_CAPTURE = 43;
    private static final int REQ_EXPORT = 44, REQ_IMPORT = 45;
    static final String ACTION_MIRROR = "de.parkkino.MIRROR";

    // Design "Neon Glass" – dunkel, Glas-Karten, Verlauf Pink → Violett → Blau wie im Logo
    private static final int BG = 0xFF08061A, BG2 = 0xFF150B33, CARD = 0xFF141029, STROKE = 0xFF2A2350;
    private static final int TEXT = 0xFFF5F3FF, SUB = 0xFF9C97BC, ACCENT = 0xFFC4B5FD;
    private static final int OK = 0xFF34D399, BAD = 0xFFFB7185, WARN = 0xFFFBBF24;
    private static final int PINK = 0xFFFF2E63, PURPLE = 0xFF8B5CF6, BLUE = 0xFF3B82F6;
    private static final int BTN = 0xFF211B3D, INSET = 0xFF0F0C22;

    /** Eine Zeile der Status-Übersicht: ✔/✘ + Titel + Detail + Knopf. */
    private final class StatusRow {
        final TextView icon, title, detail;
        final Button btn;

        StatusRow(LinearLayout parent, String t, String btnLabel, android.view.View.OnClickListener l) {
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(10), 0, dp(10));
            icon = text("•", 17, SUB);
            icon.setGravity(android.view.Gravity.CENTER);
            icon.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(38), dp(38));
            ip.rightMargin = dp(12);
            row.addView(icon, ip);
            badge("•", SUB);
            LinearLayout col = new LinearLayout(MainActivity.this);
            col.setOrientation(LinearLayout.VERTICAL);
            title = text(t, 15, TEXT);
            title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            detail = text("", 13, SUB);
            col.addView(title);
            col.addView(detail);
            row.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            btn = pill(btnLabel, false, l);
            row.addView(btn);
            parent.addView(row);
        }

        boolean ok = true;

        /** Rundes Abzeichen: Symbol in Farbe auf leicht getöntem Kreis. */
        void badge(String glyph, int color) {
            icon.setText(glyph);
            icon.setTextColor(color);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            g.setColor((color & 0x00FFFFFF) | 0x26000000);
            g.setStroke(dp(1), (color & 0x00FFFFFF) | 0x55000000);
            icon.setBackground(g);
        }

        void set(boolean ok, String d) {
            this.ok = ok;
            badge(ok ? "✓" : "!", ok ? OK : BAD);
            detail.setText(d);
            btn.setVisibility(ok ? android.view.View.GONE : android.view.View.VISIBLE);
            refreshHero();
        }

    }

    private StatusRow unlockRow, permRow, touchRow, updateRow;
    private TextView heroChip, heroHint;
    private LinearLayout tripCard;
    private TextView tripHead, tripKm, tripWhen;
    private final TextView[] tripStat = new TextView[3];

    /** Letzte Fahrt aus dem Auto – nur zeigen, wenn es schon eine gab. */
    private void refreshTrip() {
        if (tripCard == null) return;
        CarData.Trip t = CarData.Trip.fromJson(new Prefs(this).lastTrip());
        int vis = t == null ? android.view.View.GONE : android.view.View.VISIBLE;
        tripCard.setVisibility(vis);
        if (tripHead != null) tripHead.setVisibility(vis);
        if (t == null) return;
        tripKm.setText(BrowserSurface.withUnit(CarData.km(t.km), 0.5f, SUB));
        tripWhen.setText("Angekommen " + t.when(System.currentTimeMillis()));
        tripStat[0].setText(CarData.duration(t.durationMs));
        tripStat[1].setText(t.avgKmh() > 0 ? t.avgKmh() + " km/h" : "–");
        tripStat[2].setText(t.maxKmh > 0 ? t.maxKmh + " km/h" : "–");
    }

    /** Bereit-Status im Kopf: alles grün oder wie viele Schritte noch fehlen. */
    private void refreshHero() {
        if (heroChip == null || unlockRow == null || permRow == null) return;
        int open = (unlockRow.ok ? 0 : 1) + (permRow.ok ? 0 : 1);
        heroChip.setText(open == 0 ? "●  Bereit fürs Auto" : "●  " + open + (open == 1 ? " Schritt" : " Schritte") + " offen");
        heroChip.setTextColor(open == 0 ? 0xFFB9FBC0 : 0xFFFFE08A);
        heroHint.setText(open == 0 ? "Handy verbinden → im Auto Park-Kino öffnen. Bild nur im Stand."
                : "Unten bei \"Einrichtung\" die rot markierten Punkte erledigen.");
    }
    private TextView status;      // Detailtext der Freischaltung
    private TextView log;
    private TextView updateStatus;
    private Button updateButton;
    private TextView mirrorState;
    private LinearLayout favList, podList;
    private TextView parkState;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable parkTick = new Runnable() {
        @Override
        public void run() {
            refreshPark();
            ui.postDelayed(this, 20_000);
        }
    };
    private LinearLayout crashCard;
    private TextView crashText;
    private Button mirrorStart, mirrorStop;
    private UpdateChecker.Info latest;
    private Uri pendingInstallUri = SelfApkProvider.URI;

    private final Shizuku.OnRequestPermissionResultListener permListener =
            new Shizuku.OnRequestPermissionResultListener() {
        @Override
        public void onRequestPermissionResult(int requestCode, int grantResult) {
            if (requestCode != REQ_SHIZUKU) return;
            Shizuku.removeRequestPermissionResultListener(this);
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                runOnUiThread(MainActivity.this::startReinstall);
            } else {
                say("Shizuku-Erlaubnis abgelehnt. Nochmal tippen und \"Immer erlauben\" wählen.");
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        // Vier Bereiche, unten per Leiste umschaltbar
        pStart = tabPage();
        pTiles = tabPage();
        pPods = tabPage();
        pMore = tabPage();
        pageHeader(pTiles, "Kacheln", "Deine Favoriten und alle Dienste im Auto");
        pageHeader(pPods, "Podcasts", "Abos fürs Auto – hören auch während der Fahrt");
        pageHeader(pMore, "Mehr", "Spiegeln, Sicherung und Hilfe");


        // Kopf: Autokino bei Nacht als Bild, darauf Logo, Version und Bereit-Status
        android.widget.FrameLayout heroBox = new android.widget.FrameLayout(this);
        heroBox.setBackground(new CinemaArt(getResources().getDisplayMetrics().density, 0.9f, false));
        final float heroR = dp(28);
        heroBox.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(android.view.View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), heroR);
            }
        });
        heroBox.setClipToOutline(true);
        heroBox.setElevation(dp(8));
        android.view.View heroShade = new android.view.View(this);
        heroShade.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xD9080616, 0x80080616, 0x00080616}));
        heroBox.addView(heroShade, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        android.view.View heroRim = new android.view.View(this);
        android.graphics.drawable.GradientDrawable rim = new android.graphics.drawable.GradientDrawable();
        rim.setCornerRadius(heroR);
        rim.setStroke(dp(1), 0x33FFFFFF);
        heroRim.setBackground(rim);
        heroBox.addView(heroRim, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(dp(20), dp(22), dp(20), dp(20));
        hero.setMinimumHeight(dp(220));
        hero.setGravity(android.view.Gravity.BOTTOM);
        heroBox.addView(hero, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        android.graphics.drawable.GradientDrawable lg = new android.graphics.drawable.GradientDrawable();
        lg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        lg.setColor(0x33FFFFFF);
        logo.setBackground(lg);
        logo.setPadding(dp(4), dp(4), dp(4), dp(4));
        head.addView(logo, new LinearLayout.LayoutParams(dp(60), dp(60)));
        LinearLayout htext = new LinearLayout(this);
        htext.setOrientation(LinearLayout.VERTICAL);
        htext.setPadding(dp(14), 0, 0, 0);
        TextView title = text("Park-Kino", 28, Color.WHITE);
        title.setTypeface(android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.NORMAL));
        title.setLetterSpacing(-0.01f);
        htext.addView(title);
        htext.addView(text("Kino im Auto · Version " + versionName(), 13, 0xDDFFFFFF));
        head.addView(htext);
        hero.addView(head);
        heroChip = text("", 13, Color.WHITE);
        heroChip.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        heroChip.setPadding(dp(12), dp(6), dp(12), dp(6));
        heroChip.setBackground(round(0x59000000, 14));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cp.topMargin = dp(16);
        hero.addView(heroChip, cp);
        heroHint = text("", 13, 0xE6FFFFFF);
        heroHint.setPadding(dp(2), dp(8), dp(90), 0);
        heroHint.setShadowLayer(dp(4), 0, dp(1), 0x99000000);
        hero.addView(heroHint);
        pStart.addView(heroBox);

        // Karte: letzte Fahrt (Strecke groß, darunter Dauer, Ø, Spitze)
        tripCard = card(pStart, "Letzte Fahrt");
        tripHead = (TextView) ((android.view.ViewGroup) tripCard.getParent()).getChildAt(
                ((android.view.ViewGroup) tripCard.getParent()).indexOfChild(tripCard) - 1);
        tripKm = text("", 34, TEXT);
        tripKm.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        tripCard.addView(tripKm);
        tripWhen = text("", 13, SUB);
        tripCard.addView(tripWhen);
        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < tripStat.length; i++) {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(12), dp(10), dp(12), dp(10));
            box.setBackground(round(0x14FFFFFF, 14));
            TextView lab = text(new String[]{"Fahrzeit", "Ø Tempo", "Spitze"}[i], 12, SUB);
            box.addView(lab);
            tripStat[i] = text("", 17, TEXT);
            tripStat[i].setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            box.addView(tripStat[i]);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) sp.leftMargin = dp(8);
            stats.addView(box, sp);
        }
        tripCard.addView(stats, margins(0, dp(12), 0, 0));

        // Karte 1: Status / Einrichtung
        LinearLayout setup = card(pStart, "Einrichtung");
        unlockRow = new StatusRow(setup, "Android Auto freigeschaltet", "Freischalten", v -> {
            pendingInstallUri = SelfApkProvider.URI;
            unlock();
        });
        status = unlockRow.detail;
        permRow = new StatusRow(setup, "Berechtigungen", "Erteilen", v -> requestPerms());
        touchRow = new StatusRow(setup, "Touch-Steuerung (für Spiegeln)", "Aktivieren", v -> openTouchSettings());
        updateRow = new StatusRow(setup, "Updates", "Prüfen", v -> onUpdateButton());
        updateStatus = updateRow.detail;
        updateButton = updateRow.btn;

        log = text("", 13, TEXT);
        log.setTextIsSelectable(true);
        log.setPadding(dp(12), dp(10), dp(12), dp(10));
        log.setBackground(round(INSET, 10));
        log.setVisibility(android.view.View.GONE);
        setup.addView(log, margins(0, dp(8), 0, 0));

        // Karte 2: Spiegeln
        LinearLayout mirror = card(pMore, "Handy-Bildschirm im Auto");
        mirror.addView(text("Für echte Apps wie YouTube- oder Spotify-App. Handy quer halten für ein großes Bild.", 14, SUB));
        mirrorState = text("", 15, TEXT);
        mirrorState.setPadding(0, dp(8), 0, dp(8));
        mirror.addView(mirrorState);
        LinearLayout mrow = new LinearLayout(this);
        mrow.setOrientation(LinearLayout.HORIZONTAL);
        mirrorStart = pill("Spiegeln starten", true, v -> startMirror());
        mirrorStop = pill("Beenden", false, v -> {
            startService(new Intent(this, MirrorService.class).setAction(MirrorService.ACTION_STOP));
            mirrorState.postDelayed(this::refreshChecks, 400);
        });
        mrow.addView(mirrorStart, new LinearLayout.LayoutParams(0, dp(48), 1f));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        sp.leftMargin = dp(10);
        mrow.addView(mirrorStop, sp);
        mirror.addView(mrow);

        // Karte 3: Favoriten fürs Auto
        LinearLayout favs = card(pTiles, "Favoriten im Auto");
        favs.addView(text("Erscheinen im Auto als Kacheln unter \"Apps\". Reihenfolge mit ▲ ▼ ändern.", 14, SUB));
        favList = new LinearLayout(this);
        favList.setOrientation(LinearLayout.VERTICAL);
        favs.addView(favList);
        favs.addView(pill("+ Favorit hinzufügen", true, v -> addFavoriteDialog()), margins(0, dp(8), 0, 0));

        // Alle Dienste mit ihren echten Logos
        LinearLayout svc = card(pTiles, "Im Auto dabei");
        svc.addView(text("Im Auto unter \"Apps\" – die beliebtesten (und deine Favoriten) auch groß auf dem Startbildschirm.", 14, SUB));
        serviceGrid = new LinearLayout(this);
        serviceGrid.setOrientation(LinearLayout.VERTICAL);
        svc.addView(serviceGrid, margins(0, dp(8), 0, 0));

        // Karte: Parkuhr
        LinearLayout trip = card(pStart, "Parkuhr");
        parkState = text("", 16, TEXT);
        parkState.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        trip.addView(parkState);
        trip.addView(text("Erinnerung 10 Minuten vor Ablauf – am Handy und im Auto.", 13, SUB));
        LinearLayout prow = new LinearLayout(this);
        prow.setOrientation(LinearLayout.HORIZONTAL);
        int[][] choices = {{30}, {60}, {120}, {0}};
        String[] labels = {"30 Min", "1 Std", "2 Std", "Aus"};
        for (int i = 0; i < choices.length; i++) {
            final int m = choices[i][0];
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
            if (i > 0) lp.leftMargin = dp(8);
            prow.addView(pill(labels[i], m > 0, v -> {
                ParkTimer.set(this, m);
                refreshPark();
                Toast.makeText(this, m > 0 ? "Parkuhr gestellt" : "Parkuhr aus", Toast.LENGTH_SHORT).show();
            }), lp);
        }
        trip.addView(prow, margins(0, dp(10), 0, 0));

        // Karte: Podcasts
        LinearLayout pods = card(pPods, "Meine Podcasts");
        pods.addView(text("Im Auto unter Apps → Podcasts. Dort auch suchen und abonnieren.", 14, SUB));
        podList = new LinearLayout(this);
        podList.setOrientation(LinearLayout.VERTICAL);
        pods.addView(podList);
        pods.addView(pill("+ Podcast per RSS-Adresse", false, v -> addPodcastDialog()), margins(0, dp(8), 0, 0));

        // Karte: Sicherung
        LinearLayout backup = card(pMore, "Sicherung");
        backup.addView(text("Favoriten, Podcasts, Warteschlange, Verlauf und Einstellungen als Datei sichern – "
                + "z. B. vor einem Handywechsel.", 14, SUB));
        LinearLayout brow = new LinearLayout(this);
        brow.setOrientation(LinearLayout.HORIZONTAL);
        brow.addView(pill("Sichern", true, v -> exportBackup()), new LinearLayout.LayoutParams(0, dp(48), 1f));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        blp.leftMargin = dp(10);
        brow.addView(pill("Wiederherstellen", false, v -> importBackup()), blp);
        backup.addView(brow, margins(0, dp(10), 0, 0));

        // Absturzbericht (nur sichtbar, wenn etwas passiert ist)
        crashCard = card(pStart, "Absturzbericht");
        crashCard.addView(text("Park-Kino ist abgestürzt. Bericht kopieren und Claude schicken – damit lässt sich der Fehler finden.", 14, SUB));
        crashText = text("", 11, SUB);
        crashText.setMaxLines(6);
        crashText.setPadding(0, dp(8), 0, dp(8));
        crashCard.addView(crashText);
        LinearLayout crow = new LinearLayout(this);
        crow.setOrientation(LinearLayout.HORIZONTAL);
        crow.addView(pill("Bericht kopieren", true, v -> {
            String c = new Prefs(this).crash();
            if (c == null) return;
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Park-Kino Absturz", c));
            Toast.makeText(this, "Kopiert – jetzt im Chat einfügen", Toast.LENGTH_SHORT).show();
        }), new LinearLayout.LayoutParams(0, dp(48), 1f));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(0, dp(48), 1f);
        dl.leftMargin = dp(10);
        crow.addView(pill("Löschen", false, v -> {
            new Prefs(this).crash(null);
            refreshCrash();
        }), dl);
        crashCard.addView(crow);

        // Karte 4: Hilfe (aufklappbar)
        LinearLayout help = card(pMore, "Hilfe & Bedienung");
        TextView helpText = text(HELP, 14, SUB);
        helpText.setVisibility(android.view.View.GONE);
        Button helpBtn = pill("Anleitung anzeigen", false, null);
        helpBtn.setOnClickListener(v -> {
            boolean show = helpText.getVisibility() != android.view.View.VISIBLE;
            helpText.setVisibility(show ? android.view.View.VISIBLE : android.view.View.GONE);
            helpBtn.setText(show ? "Anleitung ausblenden" : "Anleitung anzeigen");
        });
        help.addView(helpBtn);
        help.addView(helpText);
        help.addView(pill("PC-Befehl kopieren (ohne Shizuku)", false, v -> copyPcCommand()),
                margins(0, dp(8), 0, 0));

        scroll = new ScrollView(this);
        scroll.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{BG2, BG, BG}));
        LinearLayout pages = new LinearLayout(this);
        pages.setOrientation(LinearLayout.VERTICAL);
        for (LinearLayout pg : new LinearLayout[]{pStart, pTiles, pPods, pMore}) pages.addView(pg);
        scroll.addView(pages);

        FrameLayout shell = new FrameLayout(this);
        shell.addView(scroll);
        nav = buildNav();
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(66), android.view.Gravity.BOTTOM);
        np.setMargins(dp(14), 0, dp(14), dp(14));
        shell.addView(nav, np);
        // Rand-zu-Rand (Android 15): Platz für Statusleiste oben und Gestenleiste unten lassen
        shell.setOnApplyWindowInsetsListener((v, in) -> {
            int top, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars());
                top = i.top;
                bottom = i.bottom;
            } else {
                top = in.getSystemWindowInsetTop();
                bottom = in.getSystemWindowInsetBottom();
            }
            for (LinearLayout pg : new LinearLayout[]{pStart, pTiles, pPods, pMore}) {
                pg.setPadding(dp(16), top + dp(16), dp(16), bottom + dp(110));
            }
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) nav.getLayoutParams();
            lp.bottomMargin = bottom + dp(12);
            nav.setLayoutParams(lp);
            return in;
        });
        setContentView(shell);
        showTab(0, false);
        UpdateJob.schedule(this);
    }

    // ---------------- Bereiche & Leiste unten ----------------

    private LinearLayout pStart, pTiles, pPods, pMore, nav, serviceGrid;
    private ScrollView scroll;
    private int tab = -1;
    private static final String[] TAB_NAMES = {"Start", "Kacheln", "Podcasts", "Mehr"};
    private static final int[] TAB_ICONS = {R.drawable.ic_home, R.drawable.ic_apps, R.drawable.ic_podcast, R.drawable.ic_more};

    private LinearLayout tabPage() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(16), dp(40), dp(16), dp(110));
        return p;
    }

    /** Große Überschrift oben in einem Bereich. */
    private void pageHeader(LinearLayout p, String title, String sub) {
        TextView t = text(title, 32, TEXT);
        t.setTypeface(android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.NORMAL));
        p.addView(t);
        TextView s = text(sub, 14, SUB);
        s.setPadding(0, dp(2), 0, 0);
        p.addView(s);
    }

    private LinearLayout buildNav() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xF21C1638, 0xF2120E26});
        g.setCornerRadius(dp(33));
        g.setStroke(dp(1), 0xFF332A60);
        bar.setBackground(g);
        bar.setElevation(dp(16));
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(android.view.Gravity.CENTER);
            android.widget.ImageView ic = new android.widget.ImageView(this);
            ic.setImageResource(TAB_ICONS[i]);
            item.addView(ic, new LinearLayout.LayoutParams(dp(22), dp(22)));
            TextView l = text(TAB_NAMES[i], 11, SUB);
            l.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            l.setGravity(android.view.Gravity.CENTER);
            item.addView(l);
            item.setClickable(true);
            item.setOnClickListener(v -> showTab(idx, true));
            bar.addView(item, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        }
        return bar;
    }

    /** Bereich wechseln (mit kurzem Einblenden). */
    void showTab(int i, boolean animate) {
        LinearLayout[] pages = {pStart, pTiles, pPods, pMore};
        if (i == tab) {
            scroll.smoothScrollTo(0, 0);
            return;
        }
        tab = i;
        for (int k = 0; k < pages.length; k++) pages[k].setVisibility(k == i ? android.view.View.VISIBLE : android.view.View.GONE);
        scroll.scrollTo(0, 0);
        if (animate) {
            pages[i].setAlpha(0f);
            pages[i].setTranslationY(dp(10));
            pages[i].animate().alpha(1f).translationY(0f).setDuration(220).start();
        }
        for (int k = 0; k < nav.getChildCount(); k++) {
            LinearLayout item = (LinearLayout) nav.getChildAt(k);
            boolean on = k == i;
            if (on) {
                android.graphics.drawable.GradientDrawable sel = new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, new int[]{PINK, PURPLE});
                sel.setCornerRadius(dp(27));
                item.setBackground(sel);
            } else {
                item.setBackground(null);
            }
            ((android.widget.ImageView) item.getChildAt(0)).setColorFilter(on ? Color.WHITE : SUB);
            ((TextView) item.getChildAt(1)).setTextColor(on ? Color.WHITE : SUB);
        }
    }

    /** Raster mit allen Diensten und ihren Logos (Logos kommen nach, sobald geladen). */
    private void refreshServices() {
        if (serviceGrid == null) return;
        serviceGrid.removeAllViews();
        LinearLayout row = null;
        for (int i = 0; i < Services.ALL.length; i++) {
            Services.Service sv = Services.ALL[i];
            if (i % 4 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                serviceGrid.addView(row, margins(0, dp(8), 0, 0));
            }
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            android.widget.ImageView ic = logoView(sv.name, sv.color, sv.url, 52);
            cell.addView(ic, new LinearLayout.LayoutParams(dp(52), dp(52)));
            TextView n = text(sv.name, 11, TEXT);
            n.setGravity(android.view.Gravity.CENTER);
            n.setMaxLines(1);
            n.setPadding(dp(2), dp(4), dp(2), 0);
            cell.addView(n, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            row.addView(cell, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        if (row != null) {
            while (row.getChildCount() < 4) row.addView(new android.view.View(this),
                    new LinearLayout.LayoutParams(0, 1, 1f));
        }
    }

    /** Logo als abgerundete Kachel; lädt das echte Logo nach und tauscht es dann aus. */
    private android.widget.ImageView logoView(String name, int color, String url, int sizeDp) {
        final android.widget.ImageView ic = new android.widget.ImageView(this);
        ic.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        android.graphics.Bitmap real = SiteIcons.cached(this, url);
        ic.setImageBitmap(SiteIcons.tile(name, color, real));
        if (real == null) {
            SiteIcons.fetch(this, url, () -> {
                android.graphics.Bitmap now = SiteIcons.cached(this, url);
                if (now != null) ic.setImageBitmap(SiteIcons.tile(name, color, now));
            });
        }
        ic.setElevation(dp(3));
        final float corner = 30f / SiteIcons.SIZE;
        ic.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(android.view.View v, android.graphics.Outline o) {
                int in = Math.round(v.getWidth() * 4f / SiteIcons.SIZE);
                o.setRoundRect(in, in, v.getWidth() - in, v.getHeight() - in, v.getWidth() * corner);
            }
        });
        return ic;
    }

    private void refreshCrash() {
        if (crashCard == null) return;
        String c = new Prefs(this).crash();
        int vis = c == null ? android.view.View.GONE : android.view.View.VISIBLE;
        crashCard.setVisibility(vis);
        // Überschrift steht direkt vor der Karte
        android.view.ViewGroup parent = (android.view.ViewGroup) crashCard.getParent();
        int i = parent.indexOfChild(crashCard);
        if (i > 0) parent.getChildAt(i - 1).setVisibility(vis);
        if (c != null) crashText.setText(c);
    }

    /** Nach einem Update einmal zeigen, was neu ist. */
    private void showWhatsNew() {
        Prefs p = new Prefs(this);
        int cur = UpdateChecker.currentCode(this);
        if (p.lastSeenVersion() >= cur) return;
        p.lastSeenVersion(cur);
        new android.app.AlertDialog.Builder(this, R.style.PkDialog)
                .setCustomTitle(whatsNewBanner())
                .setMessage(WHATS_NEW)
                .setPositiveButton("Super", null)
                .show();
    }

    /** Titelbild der "Neu in"-Meldung: Autokino bei Nacht, darauf Name und Version. */
    private android.view.View whatsNewBanner() {
        android.widget.FrameLayout wrap = new android.widget.FrameLayout(this);
        wrap.setPadding(dp(16), dp(16), dp(16), 0);
        android.widget.FrameLayout b = new android.widget.FrameLayout(this);
        b.setBackground(new CinemaArt(getResources().getDisplayMetrics().density, 0.82f, false));
        final float r = dp(20);
        b.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(android.view.View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r);
            }
        });
        b.setClipToOutline(true);
        android.view.View shade = new android.view.View(this);
        shade.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xCC080616, 0x40080616, 0x00080616}));
        b.addView(shade, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(18), 0, dp(18), dp(16));
        TextView k = text("NEU", 11, 0xFFFFB3C7);
        k.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        k.setLetterSpacing(0.2f);
        t.addView(k);
        TextView h = text("Park-Kino " + versionName(), 24, Color.WHITE);
        h.setTypeface(android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.NORMAL));
        t.addView(h);
        b.addView(t, new android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM | android.view.Gravity.START));
        wrap.addView(b, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT, dp(150)));
        return wrap;
    }

    private static final String WHATS_NEW =
            "• 5.0 – das große Grafik-Update:\n"
            + "   – Neues Kino-Home im Auto: großes Titelbild zum Weiterschauen mit Fortschritt "
            + "(\"Weiter bei 20:34 · noch 25 Min.\"), Begrüßung, Uhr und Status, \"Zuletzt gesehen\" mit Vorschaubildern "
            + "und alle Apps in einer Reihe\n"
            + "   – Letzte Fahrt: Strecke, Fahrzeit, Ø und Spitze werden gespeichert – im Kino-Home und hier in der App\n"
            + "   – Eigene Autokino-Grafik: Sternenhimmel, leuchtende Leinwand, Autos mit Rücklichtern – "
            + "im Auto, in der App und hier oben\n"
            + "   – Sperrbild: weicher Farbschein vom Titelbild hinter \"Läuft gerade\"\n"
            + "   – Neuer Kopfbereich in der Handy-App\n"
            + "• 4.5.1: Nachtmodus springt nicht mehr bei jeder Brücke, jedem Tunnel oder Schatten um – "
            + "die Seite wird erst dunkel, wenn das Auto eine Minute lang auf Nacht steht\n"
            + "• 4.5: Ein paar Fahrdaten mehr, ohne Gedränge – Fahrtrichtung und Höhe über dem Meer in der Leiste, "
            + "oben der Ort und der Handy-Akku (grün beim Laden, Warnung wenn das Handy heiß wird). "
            + "Dazu ein Leistungs-Update: das Sperrbild zeichnet nur noch neu, was sich ändert – "
            + "flüssiger, kühleres Handy, weniger Akku; sparsamere Abfragen der Webseite\n"
            + "• 4.4: Sperrbild aufgeräumt – nur noch das Wichtige: Tank und Reichweite (wenn das Auto sie liefert), "
            + "Strecke, Fahrzeit, Ø-Tempo und Höchsttempo in einer ruhigen Leiste\n"
            + "• 4.3.1: Sperrbild und Startbildschirm passen jetzt auf jedes Autodisplay – nichts rutscht mehr "
            + "unter die Leiste (z. B. Ø-Tempo), auch bei großer Schrift am Handy\n"
            + "• 4.3: Noch mehr Fahrdaten im Sperrbild – Baujahr und Kraftstoff, Standzeit, heute gefahren, "
            + "Höhenmeter bergauf, Sonnenauf-/-untergang, Ort und Handy-Akku; Tacho-Abgleich: das Tempo "
            + "wird wie die Tachonadel angezeigt (Tachos zeigen bauartbedingt mehr, Standard +5 %, "
            + "einstellbar unter ⋮ → Darstellung); Höchsttempo ohne GPS-Ausreißer\n"
            + "• 4.2.1: Titelbild im Sperrbild jetzt bei allen Diensten – das feste Bild zur Sendung, "
            + "zum Stream oder Podcast (wie ein Album-Cover), nicht nur bei YouTube\n"
            + "• 4.2: Sperrbild komplett neu im Cockpit-Stil – Tacho in der Mitte mit leuchtendem Bogen, "
            + "Umgebungslicht in der Farbe des Tempos und Marke fürs Höchsttempo; links Tank und Reichweite "
            + "mit Balken, rechts was gerade läuft mit Vorschaubild und Fortschritt, unten die Fahrtwerte\n"
            + "• 4.1: Fahrdaten im Sperrbild neben dem Tacho – Tank, Reichweite und Kilometerstand "
            + "(wenn das Auto sie an Android Auto liefert; dafür bei Berechtigungen \"Mehr Daten\" tippen), "
            + "dazu Strecke, Fahrzeit, Ø-Tempo, Höchsttempo, Richtung und Höhe\n"
            + "• 4.0.1: Neuer Tacho im Sperrbild – LED-Segmente im Neon-Verlauf, Skala bis 200 km/h, "
            + "leuchtende Spitze und Glas-Scheibe\n\n"
            + "★ 4.0 – das große Design-Update:\n"
            + "• Handy-App mit Leiste unten: Start, Kacheln, Podcasts, Mehr\n"
            + "• Favoriten und alle Dienste mit echten Logos\n"
            + "• Neue dunkle Dialoge im Neon-Stil\n"
            + "• Im Auto: farbige Symbole in allen Menüs, Logos in Verlauf, Tabs und Warteschlange\n"
            + "• Neon-Ladebalken beim Laden einer Seite\n"
            + "• Hinweise im Auto als leuchtende Glas-Pille statt grauer Meldung\n"
            + "• \"Weiterschauen\" mit Vorschaubild des Videos\n"
            + "• Kacheln gleiten beim Start nacheinander herein\n"
            + "• Sperrbild: tanzende Musik-Balken zeigen, dass der Ton weiterläuft\n\n"
            + "• 3.1.2: DAZN-Kachel im Auto; Hinweis, dass Shizuku nach dem Freischalten wieder deinstalliert "
            + "werden darf (DAZN & Banking-Apps starten sonst nicht)\n"
            + "• 3.1.1: Echte App-Symbole – ARD, ZDF, YouTube, Netflix & Co. zeigen ihr richtiges Logo "
            + "(wird einmal von der Seite geladen, wie im Browser; ohne Netz bleibt der Buchstabe)\n"
            + "• 3.1: Neues Design – Kino-Home im Auto mit Uhr, \"Weiterschauen\" und großen App-Kacheln, "
            + "Sperrbild mit leuchtendem Tacho-Ring, neue Tastatur, neue App-Symbole und eine neu gestaltete Handy-App\n"
            + "• 3.0.8: Fehlersuche – 9 Fehler behoben: Fahrsperre gab mit einem alten GPS-Wert frei, "
            + "doppelte GPS-Werte wurden doppelt gezählt, Steuerung über Benachrichtigung/Lenkrad fiel nach "
            + "Neuverbinden aus, Spiegeln wurde beim Neuverbinden beendet, Parkuhr meldete im Auto kein "
            + "\"abgelaufen\", Videolänge fehlte in der Benachrichtigung, abgelehnte Tacho-Erlaubnis ließ sich "
            + "nicht mehr erteilen\n"
            + "• 3.0.7: Sperrbild-Fix: Die Erlaubnis \"Geschwindigkeit des Autos\" ging bei einem Update verloren und "
            + "konnte nicht neu erteilt werden – jetzt wieder über \"Berechtigungen\" → \"Erteilen\". "
            + "Vollbild ist Standard, die Knöpfe erscheinen beim Antippen. Startbildschirm ist zurück, "
            + "Zurück-Taste schließt ihn\n"
            + "• 3.0.6: Fahrerkennung standardmäßig Automatisch: GPS, und wenn GPS keine Daten liefert, der Tacho\n"
            + "• 3.0.5: Sperrbild-Fix Teil 2: GPS bleibt auch bei ausgeschaltetem Handy-Display wach, "
            + "das Sperrbild sagt genau, was fehlt, und im Auto unter ⋮ → Darstellung → Fahrerkennung "
            + "kannst du zwischen GPS und Tacho des Autos wählen\n"
            + "• 3.0.4: Sperrbild ging nicht weg – behoben: GPS gibt das Bild auch unter Dach frei, "
            + "der Grund fürs Sperrbild steht wieder lesbar darunter, Standort-Erlaubnis führt notfalls direkt "
            + "zu den Einstellungen\n"
            + "• 3.0.3: Tacho vom Auto wieder für die große Geschwindigkeitsanzeige – "
            + "die Fahrsperre selbst entscheidet weiter nur über GPS\n"
            + "• 3.0.2: Fahrsperre nur noch über GPS. Dafür muss der Standort erlaubt sein\n"
            + "• 3.0.1: Datensparmodus entfernt\n\n"
            + "★ 3.0 – das große Update:\n"
            + "• Podcasts: im Auto suchen, abonnieren, hören – mit Weiterhören an der letzten Stelle\n"
            + "• Warteschlange: Videos für später sammeln, sie laufen automatisch nacheinander\n"
            + "• Parkuhr: Erinnerung 10 Minuten vor Ablauf, im Auto und am Handy\n"
            + "• Klang: Sprache klar, Mehr Bass, Mehr Höhen\n"
            + "• Größere Untertitel, gut lesbar auf dem Autodisplay\n"
            + "• Bei Anrufen pausieren, danach weiter\n"
            + "• Beim Verbinden mit dem Auto da weiterspielen, wo du aufgehört hast\n"
            + "• Sicherung: Einstellungen, Favoriten & Podcasts als Datei sichern\n"
            + "• Beim Fahren: Geschwindigkeit groß im Sperrbild\n"
            + "• Netflix & Co.: neuer Versuch beim Kopierschutz (klappt je nach Dienst)\n"
            + "• Neues Design passend zum Logo\n\n"
            + "• 2.8.1: Neues App-Logo – Autokino bei Nacht (passt sich auf Android 13+ auch an das Design-Thema an)\n"
            + "• 2.8: Kino-Modus – Videos gehen beim Start automatisch ins Vollbild über die ganze "
            + "Autofläche (ohne Rand, nur ⏯ ← ⋮). Abschalten: ⋮ → Darstellung & Ton → \"Videos automatisch groß\"\n"
            + "• 2.7.1: 12 Fehler behoben – u. a. Absturzgefahr beim Trennen vom Auto, Benachrichtigungen "
            + "für Wiedergabe und Spiegeln kamen sich in die Quere, stumme Vorschau-Videos stoppten Musik, "
            + "\"Mehr …\" bei vielen Kacheln\n"
            + "• Wiedergabe-Menü: Tempo 0,75× bis 2×, Schlaf-Timer, Werbeblöcke in YouTube-Videos überspringen\n"
            + "• Neue Kacheln: YouTube Music, ARD Audiothek, Arte, 3sat, Pluto TV, SoundCloud, Deezer\n"
            + "• Nachtmodus automatisch: dunkel, wenn das Auto auf Nacht schaltet\n"
            + "• Schneller und sparsamer: Hintergrund-Tabs ruhen; weniger Arbeit pro Sekunde\n"
            + "• Stabiler: stürzt eine Seite ab, wird sie neu geladen statt die App zu beenden\n"
            + "• Absturzbericht zum Kopieren hier in der App\n\n"
            + "Seit 2.6: Radio, Tabs, Verlauf, Weiterschauen, ⏪ ▶ ⏩, Ton im Hintergrund, Uhr beim Fahren, "
            + "Lautstärke-Ausgleich, Favoriten am Handy.";

    /** Liste der Favoriten mit ▲ ▼ ✕. */
    private void refreshFavorites() {
        if (favList == null) return;
        favList.removeAllViews();
        Prefs p = new Prefs(this);
        List<Prefs.Fav> l = p.favorites();
        if (l.isEmpty()) {
            TextView e = text("Noch keine Favoriten. Im Auto: ⋮ → \"Als Favorit speichern\" oder hier hinzufügen.", 14, SUB);
            e.setPadding(0, dp(10), 0, 0);
            favList.addView(e);
            return;
        }
        for (int i = 0; i < l.size(); i++) {
            final int idx = i;
            Prefs.Fav f = l.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(8), 0, dp(4));
            if (Radio.isRadio(f.url) || Podcasts.isPodcast(f.url)) {
                TextView g = text(Radio.isRadio(f.url) ? "📻" : "🎙", 20, TEXT);
                g.setGravity(android.view.Gravity.CENTER);
                g.setBackground(round(BTN, 12));
                LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(dp(44), dp(44));
                gl.rightMargin = dp(12);
                row.addView(g, gl);
            } else {
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(dp(44), dp(44));
                ll.rightMargin = dp(12);
                row.addView(logoView(f.title, 0xFFF59E0B, f.url, 44), ll);
            }
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView t = text(f.title, 15, TEXT);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView u = text(f.url.startsWith(Radio.SCHEME) ? "Radio" : Podcasts.isPodcast(f.url) ? "Podcast"
                    : (SiteIcons.key(f.url) != null ? SiteIcons.key(f.url) : f.url), 12, SUB);
            u.setSingleLine(true);
            u.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(t);
            col.addView(u);
            row.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(mini("▲", i > 0, v -> { p.moveFavorite(idx, -1); refreshFavorites(); }));
            row.addView(mini("▼", i < l.size() - 1, v -> { p.moveFavorite(idx, 1); refreshFavorites(); }));
            row.addView(mini("✕", true, v -> { p.removeFavorite(f.url); refreshFavorites(); }));
            favList.addView(row);
        }
    }

    private Button mini(String label, boolean enabled, android.view.View.OnClickListener l) {
        Button b = pill(label, false, l);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(dp(44));
        b.setMinimumWidth(dp(44));
        b.setEnabled(enabled);
        b.setAlpha(enabled ? 1f : 0.3f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(44), dp(44));
        lp.leftMargin = dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    private void addFavoriteDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        android.widget.EditText name = new android.widget.EditText(this);
        name.setHint("Name, z. B. Sportschau");
        name.setSingleLine(true);
        android.widget.EditText url = new android.widget.EditText(this);
        url.setHint("Adresse, z. B. sportschau.de");
        url.setSingleLine(true);
        url.setInputType(android.text.InputType.TYPE_TEXT_VARIATION_URI);
        box.addView(name);
        box.addView(url);
        new android.app.AlertDialog.Builder(this, R.style.PkDialog)
                .setTitle("Favorit hinzufügen")
                .setView(box)
                .setPositiveButton("Speichern", (d, w) -> {
                    String u = url.getText().toString().trim();
                    if (u.isEmpty()) return;
                    if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
                    String n = name.getText().toString().trim();
                    new Prefs(this).addFavorite(n.isEmpty() ? u : n, u);
                    refreshFavorites();
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private static final String CAR_SPEED = "com.google.android.gms.permission.CAR_SPEED";
    // Freiwillig, nur für die Fahrdaten im Sperrbild
    private static final String CAR_FUEL = "com.google.android.gms.permission.CAR_FUEL";
    private static final String CAR_MILEAGE = "com.google.android.gms.permission.CAR_MILEAGE";

    /** Pflicht: Standort (Fahrerkennung per GPS) und Benachrichtigungen. Tacho nur für die Anzeige. */
    private void requestPerms() {
        requestPermissions(Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS, CAR_SPEED,
                        CAR_FUEL, CAR_MILEAGE}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION, CAR_SPEED, CAR_FUEL, CAR_MILEAGE}, 1);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        refreshChecks();
        // Dauerhaft abgelehnt (Android fragt dann nicht mehr) → direkt zu den App-Einstellungen
        if (requestCode != 1) return;
        boolean locBlocked = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION);
        boolean carBlocked = checkSelfPermission(CAR_SPEED) != PackageManager.PERMISSION_GRANTED
                && !shouldShowRequestPermissionRationale(CAR_SPEED);
        if (locBlocked || carBlocked) {
            android.widget.Toast.makeText(this, "Berechtigungen → "
                    + (carBlocked ? "\"Fahrzeuginformationen / Geschwindigkeit\" erlauben" : "")
                    + (carBlocked && locBlocked ? " und " : "")
                    + (locBlocked ? "Standort \"Bei Nutzung der App\" + \"Genau\"" : ""),
                    android.widget.Toast.LENGTH_LONG).show();
            try {
                startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package", getPackageName(), null)));
            } catch (Exception ignored) { }
        }
    }

    /** Aktualisiert Berechtigungen, Touch-Steuerung und Spiegel-Status. */
    private void refreshChecks() {
        boolean loc = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean notif = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        boolean tacho = checkSelfPermission(CAR_SPEED) == PackageManager.PERMISSION_GRANTED;
        boolean all = loc && notif && tacho;
        boolean extra = checkSelfPermission(CAR_FUEL) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(CAR_MILEAGE) == PackageManager.PERMISSION_GRANTED;
        permRow.set(all, all ? "Standort, Geschwindigkeit des Autos und Benachrichtigungen erlaubt"
                        + (extra ? " · Tank & Kilometerstand für die Fahrdaten erlaubt"
                                 : " · Optional: \"Mehr Daten\" für Tank & Kilometerstand im Sperrbild")
                : !tacho ? "Geschwindigkeit des Autos fehlt – nötig, damit das Bild im Stand angeht"
                : !loc ? "Genauer Standort fehlt – nötig für die Fahrerkennung per GPS"
                : "Benachrichtigungen fehlen – für Updates und Wiedergabe");
        if (all && !extra) {                     // freiwillige Erlaubnis trotzdem anbieten
            permRow.btn.setText("Mehr Daten");
            permRow.btn.setVisibility(android.view.View.VISIBLE);
        } else if (!all) {
            permRow.btn.setText("Erteilen");
        }
        boolean touch = TouchService.isEnabled();
        touchRow.set(touch, touch ? "Aktiv" : "Nur nötig, wenn du den Bildschirm spiegeln willst");
        boolean m = MirrorManager.get().isActive();
        mirrorState.setText(m ? "● Spiegeln läuft" : "○ Spiegeln aus");
        mirrorState.setTextColor(m ? OK : SUB);
        mirrorStart.setEnabled(!m);
        mirrorStop.setEnabled(m);
        mirrorStart.setAlpha(m ? 0.4f : 1f);
        mirrorStop.setAlpha(m ? 1f : 0.4f);
    }

    private LinearLayout card(LinearLayout page, String heading) {
        TextView h = text(heading, 12, ACCENT);
        h.setAllCaps(true);
        h.setLetterSpacing(0.14f);
        h.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        page.addView(h, margins(dp(6), dp(26), 0, dp(10)));
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(10), dp(16), dp(16));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF1A1533, CARD});
        g.setCornerRadius(dp(22));
        g.setStroke(dp(1), STROKE);
        c.setBackground(g);
        page.addView(c);
        return c;
    }

    private Button pill(String label, boolean primary, android.view.View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        if (primary) {
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, new int[]{PINK, PURPLE});
            g.setCornerRadius(dp(16));
            b.setBackground(g);
        } else {
            android.graphics.drawable.GradientDrawable g = round(BTN, 16);
            g.setStroke(dp(1), STROKE);
            b.setBackground(g);
        }
        b.setPadding(dp(16), 0, dp(16), 0);
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setStateListAnimator(null);
        if (l != null) b.setOnClickListener(l);
        return b;
    }

    private android.graphics.drawable.GradientDrawable round(int color, int radiusDp) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private LinearLayout.LayoutParams margins(int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(l, t, r, b);
        return lp;
    }

    /** Echte App-Symbole schon am Handy laden, damit sie im Auto sofort da sind (nur einmal je Seite). */
    private void prefetchIcons() {
        for (Services.Service sv : Services.ALL) SiteIcons.fetch(this, sv.url, null);
        for (Prefs.Fav f : new Prefs(this).favorites()) SiteIcons.fetch(this, f.url, null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        refreshChecks();
        refreshFavorites();
        refreshPodcasts();
        refreshServices();
        prefetchIcons();
        refreshCrash();
        refreshTrip();
        ui.removeCallbacks(parkTick);
        parkTick.run();
        if (!ACTION_MIRROR.equals(getIntent().getAction())) showWhatsNew();
        if (latest == null) checkForUpdate();
        if (ACTION_MIRROR.equals(getIntent().getAction())) {
            showTab(3, false);
            setIntent(new Intent(this, MainActivity.class));
            startMirror();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(parkTick);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
    }

    // ---------------- Parkuhr, Daten, Podcasts, Sicherung ----------------

    private void refreshPark() {
        if (parkState == null) return;
        String t = ParkTimer.text(this);
        parkState.setText(t == null ? "Parkuhr aus" : "Parkuhr: " + t);
        parkState.setTextColor(t == null ? TEXT : t.equals("abgelaufen") ? BAD : WARN);
    }

    private void refreshPodcasts() {
        if (podList == null) return;
        podList.removeAllViews();
        Prefs p = new Prefs(this);
        List<Prefs.Fav> l = p.podcasts();
        if (l.isEmpty()) {
            TextView e = text("Noch keine Podcasts abonniert.", 14, SUB);
            e.setPadding(0, dp(10), 0, 0);
            podList.addView(e);
            return;
        }
        for (Prefs.Fav f : l) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(8), 0, dp(4));
            TextView g = text("🎙", 20, TEXT);
            g.setGravity(android.view.Gravity.CENTER);
            android.graphics.drawable.GradientDrawable gb = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{PURPLE, BLUE});
            gb.setCornerRadius(dp(12));
            g.setBackground(gb);
            LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(dp(44), dp(44));
            gl.rightMargin = dp(12);
            row.addView(g, gl);
            TextView t = text(f.title, 15, TEXT);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(mini("✕", true, v -> { p.removePodcast(f.url); refreshPodcasts(); }));
            podList.addView(row);
        }
    }

    private void addPodcastDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        android.widget.EditText url = new android.widget.EditText(this);
        url.setHint("RSS-Adresse des Podcasts");
        url.setSingleLine(true);
        url.setInputType(android.text.InputType.TYPE_TEXT_VARIATION_URI);
        box.addView(url);
        new android.app.AlertDialog.Builder(this, R.style.PkDialog)
                .setTitle("Podcast hinzufügen")
                .setMessage("Einfacher: im Auto unter Podcasts suchen. Hier nur, wenn du die RSS-Adresse kennst.")
                .setView(box)
                .setPositiveButton("Prüfen & speichern", (d, w) -> {
                    String u = url.getText().toString().trim();
                    if (u.isEmpty()) return;
                    if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
                    final String feed = Podcasts.secure(u);
                    Toast.makeText(this, "Prüfe Podcast …", Toast.LENGTH_SHORT).show();
                    new Thread(() -> {
                        String name = null;
                        try {
                            Podcasts.Feed f = Podcasts.load(feed);
                            if (!f.episodes.isEmpty()) name = f.title == null || f.title.isEmpty() ? feed : f.title;
                        } catch (Exception ignored) { }
                        final String n = name;
                        runOnUiThread(() -> {
                            if (n == null) {
                                Toast.makeText(this, "Kein Podcast unter dieser Adresse gefunden", Toast.LENGTH_LONG).show();
                                return;
                            }
                            new Prefs(this).addPodcast(n, feed);
                            refreshPodcasts();
                            Toast.makeText(this, "Gespeichert: " + n, Toast.LENGTH_SHORT).show();
                        });
                    }).start();
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void exportBackup() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "ParkKino-Sicherung.json");
        try {
            startActivityForResult(i, REQ_EXPORT);
        } catch (Exception e) {
            Toast.makeText(this, "Dateiauswahl nicht verfügbar", Toast.LENGTH_LONG).show();
        }
    }

    private void importBackup() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*");
        try {
            startActivityForResult(i, REQ_IMPORT);
        } catch (Exception e) {
            Toast.makeText(this, "Dateiauswahl nicht verfügbar", Toast.LENGTH_LONG).show();
        }
    }

    private void writeBackup(Uri uri) {
        String json = new Prefs(this).exportJson();
        java.io.OutputStream out = null;
        try {
            try {
                out = getContentResolver().openOutputStream(uri, "wt");
            } catch (Exception e) {
                out = getContentResolver().openOutputStream(uri, "w");
            }
            if (out == null) throw new java.io.IOException("kein Zugriff");
            out.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Toast.makeText(this, "Gesichert", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Sichern fehlgeschlagen: " + e.getMessage(), Toast.LENGTH_LONG).show();
        } finally {
            try { if (out != null) out.close(); } catch (Exception ignored) { }
        }
    }

    private void readBackup(Uri uri) {
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new java.io.IOException("kein Zugriff");
            java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0 && buf.size() < 4_000_000) buf.write(b, 0, n);
            int count = new Prefs(this).importJson(buf.toString("UTF-8"));
            if (count < 0) {
                Toast.makeText(this, "Das ist keine Park-Kino-Sicherung", Toast.LENGTH_LONG).show();
                return;
            }
            Toast.makeText(this, "Wiederhergestellt (" + count + " Einstellungen)", Toast.LENGTH_SHORT).show();
            refreshFavorites();
            refreshPodcasts();
            refreshPark();
        } catch (Exception e) {
            Toast.makeText(this, "Wiederherstellen fehlgeschlagen: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ---------------- Spiegeln ----------------

    private void startMirror() {
        if (!TouchService.isEnabled()) {
            Toast.makeText(this, "Tipp: Touch-Steuerung aktivieren, damit du im Auto tippen kannst",
                    Toast.LENGTH_LONG).show();
        }
        MediaProjectionManager mpm = getSystemService(MediaProjectionManager.class);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_EXPORT || requestCode == REQ_IMPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                if (requestCode == REQ_EXPORT) writeBackup(data.getData());
                else readBackup(data.getData());
            }
            return;
        }
        if (requestCode != REQ_CAPTURE) return;
        if (resultCode != RESULT_OK || data == null) {
            say("Spiegeln abgebrochen.");
            return;
        }
        Intent i = new Intent(this, MirrorService.class)
                .putExtra(MirrorService.EXTRA_CODE, resultCode)
                .putExtra(MirrorService.EXTRA_DATA, data);
        startForegroundService(i);
        mirrorState.postDelayed(this::refreshChecks, 800);
        say("Spiegeln läuft. Im Auto Park-Kino öffnen.\n"
                + "Tipp: Handy quer halten (Auto-Drehen an) für ein großes Bild.\n"
                + "Hinweis: Netflix, Prime und Disney+ zeigen beim Spiegeln ein schwarzes Bild (Kopierschutz).");
    }

    private void openTouchSettings() {
        say("In der Liste \"Park-Kino Touch-Steuerung\" antippen und einschalten.\n"
                + "Xiaomi: unter \"Heruntergeladene Apps\".\n"
                + "Ist der Schalter gesperrt (\"Eingeschränkte Einstellung\"): Einstellungen → Apps → "
                + "Park-Kino → ⋮ oben rechts → \"Eingeschränkte Einstellungen zulassen\", dann nochmal.");
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Exception e) {
            Toast.makeText(this, "Bedienungshilfen bitte manuell öffnen", Toast.LENGTH_LONG).show();
        }
    }

    // ---------------- Status ----------------

    private boolean refreshStatus() {
        String installer = null, initiating = null;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                InstallSourceInfo si = getPackageManager().getInstallSourceInfo(getPackageName());
                installer = si.getInstallingPackageName();
                initiating = si.getInitiatingPackageName();
            } else {
                installer = getPackageManager().getInstallerPackageName(getPackageName());
            }
        } catch (Exception ignored) { }

        boolean ok = VENDING.equals(installer)
                && (Build.VERSION.SDK_INT < 30
                    || (initiating != null && !"com.android.shell".equals(initiating)));
        unlockRow.set(ok, ok ? (shizukuInstalled() || debugOn()
                        ? "Erledigt ✔ – Shizuku darf jetzt deinstalliert und Debugging ausgeschaltet werden "
                          + "(DAZN & Banking-Apps starten sonst nicht). Park-Kino bleibt im Auto; "
                          + "Shizuku nur für Updates kurz wieder installieren."
                        : "Android Auto zeigt Park-Kino an")
                : "Shizuku starten, dann \"Freischalten\" (von: " + installer + ")");
        return ok;
    }

    // ---------------- Freischaltung über Shizuku ----------------

    private void unlock() {
        say("");
        try {
            if (!Shizuku.pingBinder()) {
                say((shizukuInstalled() ? "Shizuku läuft nicht.\n"
                        : "Shizuku ist nicht installiert – kurz aus dem Play Store installieren "
                          + "(danach darf es wieder weg).\n") + "→ WLAN an, Entwickleroptionen → Kabelloses Debugging an,\n"
                        + "→ Shizuku öffnen → \"Starten\" → zurück hierher und nochmal tippen.");
                return;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.addRequestPermissionResultListener(permListener);
                Shizuku.requestPermission(REQ_SHIZUKU);
                say("Shizuku fragt gleich nach → \"Immer erlauben\" wählen.");
                return;
            }
            startReinstall();
        } catch (Throwable t) {
            say("Shizuku-Fehler: " + t);
        }
    }

    /** Startet den System-Installer als "shell" mit Play-Kennzeichnung (wie UnknownAuto, ohne Hilfsdienst). */
    private void startReinstall() {
        final String[] cmd = installCommand(pendingInstallUri);
        say("Starte Installer über Shizuku …\nGleich erscheint \"App aktualisieren?\" → \"Aktualisieren\"/\"Installieren\" "
                + "(bei Play Protect: \"Trotzdem installieren\").\nDanach Park-Kino wieder öffnen.");
        new Thread(() -> {
            String out;
            try {
                Method m = Shizuku.class.getDeclaredMethod("newProcess",
                        String[].class, String[].class, String.class);
                m.setAccessible(true);
                Process p = (Process) m.invoke(null, cmd, null, null);
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line).append('\n');
                }
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getErrorStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line).append('\n');
                }
                int code = p.waitFor();
                out = sb.toString().trim() + (code != 0 ? "\n[Exit-Code " + code + "]" : "");
            } catch (Throwable t) {
                Throwable c = t.getCause() != null ? t.getCause() : t;
                out = "Fehler: " + c;
            }
            final String o = out;
            runOnUiThread(() -> {
                boolean failed = o.contains("Error") || o.contains("Fehler") || o.contains("Exception")
                        || o.contains("Exit-Code");
                say((failed ? "✘ Hat nicht geklappt:\n" : "Installer gestartet.\n") + o
                        + (failed ? "\n\n→ Screenshot davon an Claude schicken, oder den PC-Befehl nutzen." : ""));
            });
        }).start();
    }

    private String[] installCommand() {
        return installCommand(SelfApkProvider.URI);
    }

    private String[] installCommand(Uri uri) {
        return new String[]{
                "/system/bin/am", "start",
                "-n", installerComponent(),
                "-a", "android.intent.action.INSTALL_PACKAGE",
                "-d", uri.toString(),
                "-t", SelfApkProvider.MIME,
                "--es", "android.intent.extra.INSTALLER_PACKAGE_NAME", VENDING,
                "--ez", "android.intent.extra.NOT_UNKNOWN_SOURCE", "true",
                "--ei", "android.intent.extra.INSTALL_REASON", "1",
                "--es", "android.intent.extra.REFERRER_NAME", "android-app://" + VENDING
        };
    }

    /** Der System-Paketinstaller, bevorzugt der von Google. */
    private String installerComponent() {
        Intent i = new Intent(Intent.ACTION_INSTALL_PACKAGE);
        i.setDataAndType(SelfApkProvider.URI, SelfApkProvider.MIME);
        String best = null;
        try {
            List<ResolveInfo> list = getPackageManager()
                    .queryIntentActivities(i, PackageManager.MATCH_SYSTEM_ONLY);
            for (ResolveInfo r : list) {
                String c = r.activityInfo.packageName + "/" + r.activityInfo.name;
                if ("com.google.android.packageinstaller".equals(r.activityInfo.packageName)) return c;
                if (best == null && r.activityInfo.packageName.contains("packageinstaller")) best = c;
            }
        } catch (Exception ignored) { }
        return best != null ? best
                : "com.google.android.packageinstaller/com.android.packageinstaller.InstallStart";
    }

    // ---------------- Updates ----------------

    private void checkForUpdate() {
        updateStatus.setText("Suche nach Updates …");
        new Thread(() -> {
            UpdateChecker.Info info = null;
            String err = null;
            try {
                info = UpdateChecker.fetchLatest();
            } catch (Exception e) {
                err = e.getMessage();
            }
            final UpdateChecker.Info i = info;
            final String e = err;
            runOnUiThread(() -> showUpdate(i, e));
        }).start();
    }

    private void showUpdate(UpdateChecker.Info info, String err) {
        latest = info;
        int cur = UpdateChecker.currentCode(this);
        if (info == null) {
            updateStatus.setText(err == null ? "Keine Updates gefunden."
                    : err.startsWith("Update-Server") || err.startsWith("Noch keine") ? err
                    : "Keine Verbindung zum Update-Server (" + err + ")");
            updateStatus.setTextColor(SUB);
            updateRow.badge("•", SUB);
            updateButton.setVisibility(android.view.View.VISIBLE);
            updateButton.setText("Prüfen");
        } else if (info.code > cur) {
            updateStatus.setText("★ Neue Version verfügbar: " + info.name
                    + (info.notes.isEmpty() ? "" : "\n" + info.notes));
            updateStatus.setTextColor(WARN);
            updateRow.badge("★", WARN);
            updateButton.setVisibility(android.view.View.VISIBLE);
            updateButton.setText("Aktualisieren");
        } else {
            updateStatus.setText("Aktuell (Version " + versionName() + ")");
            updateStatus.setTextColor(SUB);
            updateRow.badge("✓", OK);
            updateButton.setVisibility(android.view.View.VISIBLE);
            updateButton.setText("Prüfen");
        }
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private void onUpdateButton() {
        if (latest == null || latest.code <= UpdateChecker.currentCode(this)) {
            checkForUpdate();
            return;
        }
        final UpdateChecker.Info info = latest;
        updateButton.setEnabled(false);
        updateStatus.setText("Lade Update herunter …");
        new Thread(() -> {
            String err;
            try {
                java.io.File f = UpdateChecker.download(this, info.apkUrl, pct ->
                        runOnUiThread(() -> updateStatus.setText("Lade Update herunter … " + pct + " %")));
                err = UpdateChecker.verify(this, f);
            } catch (Exception e) {
                err = "Download fehlgeschlagen: " + e.getMessage();
            }
            final String e = err;
            runOnUiThread(() -> {
                updateButton.setEnabled(true);
                if (e != null) {
                    updateStatus.setText(e);
                    return;
                }
                updateStatus.setText("Update geladen. Installation startet …");
                installUpdate();
            });
        }).start();
    }

    /** Update mit Play-Kennzeichnung über Shizuku, sonst normal (dann danach freischalten). */
    private void installUpdate() {
        boolean shizuku;
        try {
            shizuku = Shizuku.pingBinder();
        } catch (Throwable t) {
            shizuku = false;
        }
        if (shizuku) {
            pendingInstallUri = SelfApkProvider.UPDATE_URI;
            unlock();
            return;
        }
        say((shizukuInstalled() ? "Shizuku läuft gerade nicht.\n"
                : "Shizuku ist nicht installiert (z. B. wegen DAZN entfernt) – für das Update kurz aus dem "
                  + "Play Store installieren und danach wieder löschen.\n")
                + "Am besten: Shizuku starten und nochmal \"Aktualisieren\" tippen – dann bleibt "
                + "Park-Kino in Android Auto sichtbar.\n\n"
                + "Oder jetzt normal installieren und danach mit Shizuku \"Freischalten\" tippen "
                + "(sonst zeigt Android Auto Park-Kino nicht an).");
        updateButton.setText("Normal installieren");
        updateButton.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(SelfApkProvider.UPDATE_URI, SelfApkProvider.MIME)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(i);
            } catch (Exception ex) {
                say("Installer konnte nicht geöffnet werden: " + ex.getMessage());
            }
            updateButton.setOnClickListener(x -> onUpdateButton());
        });
    }

    // ---------------- PC-Alternative ----------------

    private void copyPcCommand() {
        StringBuilder sb = new StringBuilder("adb shell");
        for (String a : installCommand()) sb.append(' ').append(a);
        String cmd = sb.toString();
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        cm.setPrimaryClip(ClipData.newPlainText("adb", cmd));
        say("PC-Befehl kopiert (z. B. per WhatsApp/Mail an dich selbst schicken):\n\n" + cmd
                + "\n\nAm PC im Ordner platform-tools ausführen, Handy per USB verbunden, "
                + "USB-Debugging an. Dann am Handy \"Aktualisieren\" tippen.");
        Toast.makeText(this, "Befehl kopiert", Toast.LENGTH_SHORT).show();
    }

    // ---------------- Hilfen ----------------

    private void say(String s) {
        log.setText(s);
        log.setVisibility(s == null || s.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
    }

    private TextView text(String s, int sp, int color) {
        TextView tv = text(s, sp);
        tv.setTextColor(color);
        return tv;
    }

    private TextView text(String s, int sp) {
        TextView tv = new TextView(this);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setText(s);
        return tv;
    }

    private Button button(String label, android.view.View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    /** Ist die Shizuku-App installiert? (DAZN u. a. verweigern dann den Start.) */
    private boolean shizukuInstalled() {
        try {
            getPackageManager().getPackageInfo("moe.shizuku.privileged.api", 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Sind Entwickleroptionen oder (kabelloses) Debugging an? Manche Apps (z. B. DAZN) starten dann nicht. */
    private boolean debugOn() {
        try {
            android.content.ContentResolver cr = getContentResolver();
            return android.provider.Settings.Global.getInt(cr, android.provider.Settings.Global.ADB_ENABLED, 0) == 1
                    || android.provider.Settings.Global.getInt(cr, "adb_wifi_enabled", 0) == 1
                    || android.provider.Settings.Global.getInt(cr,
                            android.provider.Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1;
        } catch (Exception e) {
            return false;
        }
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private static final String HELP =
            "\nSo geht's:\n\n"
            + "1. Shizuku muss laufen (Shizuku öffnen → \"Starten\" → \"Shizuku läuft\").\n"
            + "2. Oben bei \"Android Auto freigeschaltet\" auf \"Freischalten\" tippen → Shizuku-Abfrage \"Immer erlauben\" → "
            + "im Installer \"Aktualisieren\" tippen.\n"
            + "3. Park-Kino wieder öffnen: oben muss ein grünes ✔ stehen. Danach darfst du Shizuku "
            + "deinstallieren und Kabelloses Debugging ausschalten – Park-Kino bleibt im Auto. Apps wie DAZN "
            + "oder Banking starten sonst nicht. Shizuku nur für ein Update kurz wieder installieren.\n"
            + "4. Bei \"Berechtigungen\" auf \"Erteilen\" tippen und alles erlauben.\n"
            + "5. Android-Auto-Einstellungen → 10× auf \"Version\" → ⋮ → Entwicklereinstellungen → "
            + "\"Unbekannte Quellen\" an. Unter \"Launcher anpassen\" Park-Kino anhaken.\n"
            + "6. Xiaomi: Für Park-Kino und Android Auto Autostart an, Akku \"Keine Einschränkungen\".\n"
            + "7. Im Auto verbinden → App-Menü → Park-Kino.\n\n"
            + "Leiste im Auto:\n"
            + "• Kacheln = Apps: Radio, Podcasts, YouTube, Netflix, Prime, Disney+, DAZN, Twitch, Spotify, ARD, ZDF, Joyn, "
            + "RTL+, Google, deine Favoriten und \"Handy spiegeln\"\n"
            + "• Lupe = Suchen oder Adresse eingeben\n"
            + "• ← = zurück\n"
            + "• ⋮ = Menü: Warteschlange, Parkuhr, Tabs, Verlauf, Favorit, "
            + "Wiedergabe & Klang (Tempo, Schlaf-Timer, Klang, Lautstärke-Ausgleich, Untertitel, Anruf-Pause, "
            + "Weiterspielen), Darstellung (Fahrerkennung, Zoom, Dunkelmodus, Desktop, "
            + "Pause beim Losfahren, Werbung), neu laden\n"
            + "• Am Rand: bei Video/Radio ⏪ ▶/❚❚ ⏩ (10 Sekunden), sonst Pfeile hoch/runter\n\n"
            + "Weiterschauen: Park-Kino merkt sich bei längeren Videos die Stelle und springt beim "
            + "nächsten Öffnen dorthin. Alle Tabs kommen beim nächsten Start wieder.\n\n"
            + "Ton im Hintergrund: Video/Radio läuft weiter, wenn du im Auto z. B. zu Maps wechselst. "
            + "Steuern über die Benachrichtigung am Handy oder – wenn das Auto es weitergibt – die Lenkradtasten.\n\n"
            + "Spiegeln: zeigt den ganzen Handy-Bildschirm im Auto – damit laufen echte Apps "
            + "(YouTube-App, Spotify-App …). Netflix/Prime/Disney+ bleiben dabei schwarz (Kopierschutz); "
            + "im Browser über die Kacheln kann es je nach Dienst klappen.\n\n"
            + "Park-Kino merkt sich die letzte Seite. Während der Fahrt: Bild aus, Ton läuft weiter.";
}
