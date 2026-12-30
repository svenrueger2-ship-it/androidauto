package de.parkkino;

import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.model.Toggle;

import java.util.ArrayList;
import java.util.List;

/** Menü im Auto: Hauptmenü und Untermenü "Darstellung", bei Bedarf auf Seiten verteilt. */
public class MenuScreen extends Screen {

    private static final int MAIN = 0, DISPLAY = 1, PLAYBACK = 2;
    private static final float[] SPEEDS = {0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
    private static final int[] SLEEP = {0, 15, 30, 60, 90};
    static final String[] EQ = {"Normal", "Sprache klar", "Mehr Bass", "Mehr Höhen"};
    static final String[] CAPTIONS = {"wie die Seite", "groß", "sehr groß"};

    private final BrowserSurface browser;
    private final int mode, offset;

    public MenuScreen(@NonNull CarContext ctx, BrowserSurface browser) {
        this(ctx, browser, MAIN, 0);
    }

    private MenuScreen(@NonNull CarContext ctx, BrowserSurface browser, int mode, int offset) {
        super(ctx);
        this.browser = browser;
        this.mode = mode;
        this.offset = offset;
    }

    /** Spiegeln muss am Handy bestätigt werden (Android verlangt das jedes Mal). */
    static void askPhoneForMirror(CarContext ctx) {
        try {
            Intent i = new Intent(ctx, MainActivity.class)
                    .setAction(MainActivity.ACTION_MIRROR)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception ignored) { }
        CarToast.makeText(ctx, "Am Handy bestätigen: \"Jetzt starten\" (ganzer Bildschirm)",
                CarToast.LENGTH_LONG).show();
    }

    private int listLimit() { return Paging.list(getCarContext()); }

    private Row row(CarIcon icon, String title, String text, Runnable click) {
        Row.Builder b = new Row.Builder().setTitle(title).setOnClickListener(click::run);
        if (icon != null) b.setImage(icon, Row.IMAGE_TYPE_SMALL);
        if (text != null) b.addText(text);
        return b.build();
    }

    private Row toggle(CarIcon icon, String title, String text, boolean on, Toggle.OnCheckedChangeListener l) {
        Row.Builder b = new Row.Builder().setTitle(title)
                .setToggle(new Toggle.Builder(l).setChecked(on).build());
        if (icon != null) b.setImage(icon, Row.IMAGE_TYPE_SMALL);
        if (text != null) b.addText(text);
        return b.build();
    }

    /** Farbiges Menü-Symbol. */
    private CarIcon ic(int res, int color) { return NeonIcons.res(getCarContext(), res, color); }

    private static CarIcon gl(String g, int color) { return NeonIcons.glyph(g, color); }

    private List<Row> mainRows() {
        Prefs p = browser.prefs();
        String url = browser.currentPersistUrl();
        boolean fav = p.isFavorite(url);
        boolean mirror = MirrorManager.get().isActive();
        List<Row> rows = new ArrayList<>();

        rows.add(toggle(ic(R.drawable.ic_fullscreen, NeonIcons.VIOLET), "Vollbild", "Ganze Fläche – Knöpfe erscheinen beim Antippen", p.fullscreen(), on -> {
            browser.setFullscreen(on);
            getScreenManager().pop();
        }));
        if (p.fullscreen()) {   // im Vollbild fehlen diese Knöpfe in der Leiste
            rows.add(row(ic(R.drawable.ic_apps, NeonIcons.PINK), "Apps", "YouTube, Netflix, Spotify, Favoriten …", () -> {
                getScreenManager().pop();
                getScreenManager().push(new AppsScreen(getCarContext(), browser));
            }));
            rows.add(row(ic(R.drawable.ic_search, NeonIcons.BLUE), "Suchen / Adresse", null, () -> {
                getScreenManager().pop();
                getScreenManager().push(new SearchScreen(getCarContext(), browser));
            }));
        }
        if (browser.hasMedia() && !browser.inKino()) {
            rows.add(row(ic(R.drawable.ic_play, NeonIcons.ROSE), "Video groß (Kino)", "Video über die ganze Fläche", () -> {
                getScreenManager().pop();
                browser.enterKino();
            }));
        }
        rows.add(row(ic(R.drawable.ic_keyboard, NeonIcons.SLATE), browser.keyboardVisible() ? "Tastatur ausblenden" : "Tastatur",
                "Kommt auch automatisch bei Textfeldern", () -> {
                    browser.toggleKeyboard();
                    getScreenManager().pop();
                }));
        int q = p.queue().size();
        rows.add(row(ic(R.drawable.ic_queue, NeonIcons.INDIGO), "Warteschlange" + (q > 0 ? " (" + q + ")" : ""),
                "Später ansehen – läuft automatisch nacheinander", () ->
                getScreenManager().push(new QueueScreen(getCarContext(), browser, 0))));
        String park = ParkTimer.text(getCarContext());
        rows.add(row(ic(R.drawable.ic_timer, NeonIcons.AMBER), park != null ? "Parkuhr: " + park : "Parkuhr", "Erinnerung bevor die Parkzeit abläuft", () ->
                getScreenManager().push(new ParkTimerScreen(getCarContext(), 0))));
        rows.add(row(ic(R.drawable.ic_tabs, NeonIcons.CYAN), "Tabs (" + browser.tabCount() + ")", "Mehrere Seiten offen halten, z. B. Video + Musik", () ->
                getScreenManager().push(new TabsScreen(getCarContext(), browser, 0))));
        rows.add(row(ic(R.drawable.ic_history, NeonIcons.TEAL), "Verlauf", "Zuletzt besuchte Seiten", () ->
                getScreenManager().push(new HistoryScreen(getCarContext(), browser, 0))));
        rows.add(row(ic(R.drawable.ic_star, NeonIcons.ORANGE), fav ? "Favorit entfernen" : "Als Favorit speichern",
                browser.currentTitle() != null ? browser.currentTitle() : "Aktuelle Seite", () -> {
                    if (url == null) return;
                    if (fav) p.removeFavorite(url);
                    else p.addFavorite(browser.currentTitle(), url);
                    CarToast.makeText(getCarContext(), fav ? "Favorit entfernt" : "Favorit gespeichert",
                            CarToast.LENGTH_SHORT).show();
                    invalidate();
                }));
        int left = browser.sleepMinutesLeft();
        rows.add(row(ic(R.drawable.ic_play, NeonIcons.GREEN), "Wiedergabe & Klang …", "Tempo " + speedText(p.speed()) + (left > 0 ? ", Schlaf-Timer " + left + " Min." : "")
                + ", Klang: " + EQ[Math.max(0, Math.min(EQ.length - 1, p.eq()))] + ", Untertitel", () ->
                getScreenManager().push(new MenuScreen(getCarContext(), browser, PLAYBACK, 0))));
        rows.add(row(gl("Aa", NeonIcons.BLUE), "Darstellung …", "Fahrerkennung, Tacho-Abgleich, Zoom, Dunkelmodus", () ->
                getScreenManager().push(new MenuScreen(getCarContext(), browser, DISPLAY, 0))));
        rows.add(row(ic(R.drawable.ic_cast, NeonIcons.PINK), mirror ? "Spiegeln beenden" : "Handy spiegeln",
                mirror ? "Zurück zum Browser" : "Echte Apps im Auto (YouTube-App, Spotify …)", () -> {
                    if (mirror) MirrorManager.get().stop();
                    else askPhoneForMirror(getCarContext());
                    getScreenManager().pop();
                }));
        rows.add(row(ic(R.drawable.ic_reload, NeonIcons.SLATE), "Seite neu laden", null, () -> {
            browser.reload();
            getScreenManager().pop();
        }));
        return rows;
    }

    private List<Row> displayRows() {
        Prefs p = browser.prefs();
        List<Row> rows = new ArrayList<>();
        rows.add(row(gl("GPS", NeonIcons.RED), "Fahrerkennung: " + ParkGuard.name(p.lockSource()),
                "Antippen: Automatisch → Nur GPS → Nur Tacho · Bild nur im Stand", () -> {
                    ParkGuard.sourceChanged((p.lockSource() + 1) % 3);
                    invalidate();
                }));
        int plus = p.tachoPlus();
        rows.add(row(gl("km/h", NeonIcons.CYAN), "Tacho-Abgleich: " + (plus == 0 ? "aus (echtes Tempo)" : "+" + plus + " %"),
                "Tempo wie die Tachonadel" + (plus == 0 ? "" : " (echte 100 → " + (100 + plus) + ")")
                        + " · Antippen: +1 % (bis 8 %, dann aus)", () -> {
                    p.tachoPlus(plus >= 8 ? 0 : plus + 1);
                    invalidate();
                }));
        rows.add(row(gl("+", NeonIcons.BLUE), "Größer", "Zoom " + p.zoom() + " %", () -> { browser.changeZoom(10); invalidate(); }));
        rows.add(row(gl("−", NeonIcons.BLUE), "Kleiner", "Zoom " + p.zoom() + " %", () -> { browser.changeZoom(-10); invalidate(); }));
        rows.add(toggle(gl("PC", NeonIcons.SLATE), "Desktop-Modus", "Für Netflix, Prime, Spotify-Web", p.desktop(), on -> {
            browser.setDesktop(on);
            invalidate();
        }));
        rows.add(toggle(ic(R.drawable.ic_home, NeonIcons.PINK), "Startbildschirm", "Beim Öffnen: Uhr, Logo und \"Kino entsperren\"", p.welcome(), on -> {
            p.welcome(on);
            invalidate();
        }));
        rows.add(toggle(ic(R.drawable.ic_fullscreen, NeonIcons.VIOLET), "Videos automatisch groß", "Startet ein Video, geht es ins Kino-Vollbild",
                p.autoKino(), on -> {
                    p.autoKino(on);
                    invalidate();
                }));
        rows.add(toggle(ic(R.drawable.ic_moon, NeonIcons.INDIGO), "Nachtmodus automatisch", "Seiten dunkel, wenn das Auto 1 Min. auf Nacht steht", p.autoNight(), on -> {
            browser.setAutoNight(on);
            invalidate();
        }));
        if (!p.autoNight()) {
            rows.add(toggle(ic(R.drawable.ic_moon, NeonIcons.SLATE), "Dunkelmodus", "Auch helle Seiten abdunkeln", p.darkMode(), on -> {
                browser.setDarkMode(on);
                invalidate();
            }));
        }
        rows.add(toggle(ic(R.drawable.ic_pause, NeonIcons.ORANGE), "Beim Losfahren pausieren", "Sonst läuft der Ton weiter", p.pauseOnDrive(), on -> {
            p.pauseOnDrive(on);
            invalidate();
        }));
        rows.add(toggle(ic(R.drawable.ic_forward, NeonIcons.RED), "YouTube-Werbung überspringen", null, p.adSkip(), on -> {
            p.adSkip(on);
            invalidate();
        }));
        return rows;
    }

    private static String speedText(float f) {
        String t = f == (int) f ? String.valueOf((int) f) : String.valueOf(f).replace('.', ',');
        return t + "×";
    }

    private List<Row> playbackRows() {
        Prefs p = browser.prefs();
        List<Row> rows = new ArrayList<>();
        rows.add(row(gl(speedText(p.speed()), NeonIcons.GREEN), "Tempo: " + speedText(p.speed()), "Antippen zum Ändern (0,75× bis 2×)", () -> {
            float cur = p.speed();
            float next = SPEEDS[0];
            for (int i = 0; i < SPEEDS.length; i++) {
                if (Math.abs(SPEEDS[i] - cur) < 0.01f) { next = SPEEDS[(i + 1) % SPEEDS.length]; break; }
            }
            browser.setSpeed(next);
            invalidate();
        }));
        int left = browser.sleepMinutesLeft();
        rows.add(row(ic(R.drawable.ic_moon, NeonIcons.INDIGO), left > 0 ? "Schlaf-Timer: noch " + left + " Min." : "Schlaf-Timer: aus",
                "Antippen: aus → 15 → 30 → 60 → 90 Minuten", () -> {
                    int cur = browser.sleepChoice();
                    int next = 0;
                    for (int m : SLEEP) if (m > cur) { next = m; break; }
                    browser.setSleepTimer(next);
                    CarToast.makeText(getCarContext(), next == 0 ? "Schlaf-Timer aus"
                            : "Wiedergabe stoppt in " + next + " Minuten", CarToast.LENGTH_SHORT).show();
                    invalidate();
                }));
        int eq = Math.max(0, Math.min(EQ.length - 1, p.eq()));
        rows.add(row(gl("EQ", NeonIcons.CYAN), "Klang: " + EQ[eq], "Antippen: Normal → Sprache klar → Mehr Bass → Mehr Höhen", () -> {
            browser.setEq((eq + 1) % EQ.length);
            invalidate();
        }));
        rows.add(toggle(gl("dB", NeonIcons.TEAL), "Lautstärke-Ausgleich", "Leises lauter, Lautes leiser (nicht bei Netflix & Co.)",
                p.normalize(), on -> {
                    browser.setNormalize(on);
                    invalidate();
                }));
        int cap = Math.max(0, Math.min(CAPTIONS.length - 1, p.captionSize()));
        rows.add(row(gl("CC", NeonIcons.BLUE), "Untertitel: " + CAPTIONS[cap], "Antippen zum Ändern – gut lesbar im Auto", () -> {
            browser.setCaptionSize((cap + 1) % CAPTIONS.length);
            invalidate();
        }));
        rows.add(toggle(ic(R.drawable.ic_forward, NeonIcons.RED), "Werbeblöcke in Videos überspringen", "YouTube: Sponsor, Intro, Outro (SponsorBlock)",
                p.sponsorSkip(), on -> {
                    p.sponsorSkip(on);
                    invalidate();
                }));
        rows.add(toggle(ic(R.drawable.ic_phone, NeonIcons.ORANGE), "Bei Anrufen pausieren", "Läuft nach dem Auflegen weiter", p.callPause(), on -> {
            p.callPause(on);
            invalidate();
        }));
        rows.add(toggle(ic(R.drawable.ic_play, NeonIcons.GREEN), "Beim Verbinden weiterspielen", "Ton läuft da weiter, wo du aufgehört hast",
                p.autoResume(), on -> {
                    p.autoResume(on);
                    invalidate();
                }));
        return rows;
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        List<Row> rows = mode == DISPLAY ? displayRows() : mode == PLAYBACK ? playbackRows() : mainRows();
        int limit = listLimit();
        ItemList.Builder out = new ItemList.Builder();
        int end = rows.size();
        boolean more = end - offset > limit;
        if (more) end = offset + limit - 1;
        for (int i = offset; i < end; i++) out.addItem(rows.get(i));
        if (more) {
            final int next = end;
            out.addItem(row(ic(R.drawable.ic_more, NeonIcons.SLATE), "Weitere …", null, () ->
                    { getScreenManager().pop(); getScreenManager().push(new MenuScreen(getCarContext(), browser, mode, next)); }));
        }
        String title = mode == DISPLAY ? "Darstellung" : mode == PLAYBACK ? "Wiedergabe & Klang" : "Menü";
        return new ListTemplate.Builder()
                .setTitle(offset == 0 ? title : title + " (weiter)")
                .setHeaderAction(Action.BACK)
                .setSingleList(out.build())
                .build();
    }
}
