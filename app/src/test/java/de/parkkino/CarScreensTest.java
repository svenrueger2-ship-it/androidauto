package de.parkkino;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;

import androidx.car.app.OnDoneCallback;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.GridTemplate;
import androidx.car.app.model.Item;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.SearchTemplate;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.NavigationTemplate;
import androidx.car.app.serialization.Bundleable;
import androidx.car.app.testing.TestCarContext;
import androidx.car.app.testing.TestScreenManager;
import androidx.test.core.app.ApplicationProvider;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Testlauf der Auto-Oberfläche: jeder Bildschirm wird gebaut, jede Zeile/Kachel/jeder Schalter
 * einmal gedrückt und jeder dadurch geöffnete Bildschirm wieder genauso geprüft.
 */
@RunWith(RobolectricTestRunner.class)
public class CarScreensTest {

    private TestCarContext ctx;
    private BrowserSurface browser;
    private TestScreenManager sm;
    private final Set<String> visited = new HashSet<>();
    private final List<String> log = new ArrayList<>();
    private int clicks;
    private static String current = "";

    private static final OnDoneCallback DONE = new OnDoneCallback() {
        @Override public void onSuccess(Bundleable response) { }
        @Override public void onFailure(Bundleable response) {
            String why;
            try {
                why = ((androidx.car.app.FailureResponse) response.get()).getStackTrace();
            } catch (Exception e) {
                why = String.valueOf(e);
            }
            throw new AssertionError("Klick fehlgeschlagen bei " + current + ":\n" + why);
        }
    };

    @Before
    public void setUp() {
        ctx = TestCarContext.createCarContext(ApplicationProvider.getApplicationContext());
        // Auto verbunden und App im Vordergrund – wie im echten Auto
        ctx.getLifecycleOwner().mRegistry.setCurrentState(androidx.lifecycle.Lifecycle.State.RESUMED);
        browser = new BrowserSurface(ctx);
        sm = ctx.getCarService(TestScreenManager.class);
        Prefs p = browser.prefs();
        p.addFavorite("Mein Favorit", "https://example.com");
        p.addQueue("Video 1", "https://m.youtube.com/watch?v=abc");
        p.addPodcast("Testpodcast", "https://invalid.invalid/feed.xml");
        p.addHistory("Verlauf", "https://example.org");
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static String title(Template t) {
        if (t instanceof ListTemplate && ((ListTemplate) t).getTitle() != null) return ((ListTemplate) t).getTitle().toString();
        if (t instanceof GridTemplate && ((GridTemplate) t).getTitle() != null) return ((GridTemplate) t).getTitle().toString();
        return t.getClass().getSimpleName();
    }

    private static String firstItem(Template t) {
        ItemList l = t instanceof ListTemplate ? ((ListTemplate) t).getSingleList()
                : t instanceof GridTemplate ? ((GridTemplate) t).getSingleList() : null;
        if (l == null || l.getItems().isEmpty()) return "";
        Item i = l.getItems().get(0);
        if (i instanceof Row) return String.valueOf(((Row) i).getTitle());
        if (i instanceof GridItem) return String.valueOf(((GridItem) i).getTitle());
        return "";
    }

    /** Alle Bedienelemente einer Vorlage als ausführbare Klicks. */
    private List<Runnable> actions(Template t) {
        List<Runnable> out = new ArrayList<>();
        List<Item> items = new ArrayList<>();
        if (t instanceof ListTemplate && ((ListTemplate) t).getSingleList() != null) {
            items.addAll(((ListTemplate) t).getSingleList().getItems());
        } else if (t instanceof GridTemplate && ((GridTemplate) t).getSingleList() != null) {
            items.addAll(((GridTemplate) t).getSingleList().getItems());
        } else if (t instanceof SearchTemplate) {
            SearchTemplate s = (SearchTemplate) t;
            out.add(() -> s.getSearchCallbackDelegate().sendSearchSubmitted("test", DONE));
            if (s.getItemList() != null) items.addAll(s.getItemList().getItems());
        } else if (t instanceof NavigationTemplate) {
            NavigationTemplate n = (NavigationTemplate) t;
            for (ActionStrip st : new ActionStrip[]{n.getActionStrip(), n.getMapActionStrip()}) {
                if (st == null) continue;
                for (Action a : st.getActions()) {
                    if (a.getOnClickDelegate() != null) out.add(() -> a.getOnClickDelegate().sendClick(DONE));
                }
            }
        }
        for (Item i : items) {
            if (i instanceof Row) {
                Row r = (Row) i;
                if (r.getToggle() != null) {
                    boolean on = r.getToggle().isChecked();
                    out.add(() -> r.getToggle().getOnCheckedChangeDelegate().sendCheckedChange(!on, DONE));
                } else if (r.getOnClickDelegate() != null) {
                    out.add(() -> r.getOnClickDelegate().sendClick(DONE));
                }
            } else if (i instanceof GridItem && ((GridItem) i).getOnClickDelegate() != null) {
                GridItem g = (GridItem) i;
                out.add(() -> g.getOnClickDelegate().sendClick(DONE));
            }
        }
        return out;
    }

    private void explore(Screen s, int depth) {
        Template t = s.onGetTemplate();
        assertNotNull(t);
        String key = s.getClass().getSimpleName() + ":" + title(t);
        if (!visited.add(key + "|" + firstItem(t)) || depth > 5) return;
        visited.add(key);
        log.add("  ".repeat(depth) + key);
        List<Runnable> acts = actions(t);
        for (int i = 0; i < acts.size(); i++) {
            current = key + " Nr. " + (i + 1);
            int before = sm.getScreensPushed().size();
            acts.get(i).run();
            idle();
            clicks++;
            List<Screen> pushed = sm.getScreensPushed();
            for (int k = before; k < pushed.size(); k++) explore(pushed.get(k), depth + 1);
            Template again = s.onGetTemplate();          // Bildschirm nach dem Klick neu aufbauen
            List<Runnable> now = actions(again);
            if (now.size() != acts.size()) acts = now;   // Inhalt hat sich geändert (z. B. Abo)
        }
    }

    private void setField(Object o, String name, Object v) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(o, v);
    }

    @Test
    public void alleBildschirmeUndKnoepfe() throws Exception {
        explore(new BrowserScreen(ctx), 0);
        explore(new MenuScreen(ctx, browser), 0);
        explore(new AppsScreen(ctx, browser), 0);
        explore(new QueueScreen(ctx, browser, 0), 0);
        explore(new ParkTimerScreen(ctx, 0), 0);
        explore(new PodcastScreen(ctx, browser, 0), 0);
        explore(new TabsScreen(ctx, browser, 0), 0);
        explore(new HistoryScreen(ctx, browser, 0), 0);
        explore(new RadioScreen(ctx, browser, 0), 0);
        System.out.println("Geprüfte Bildschirme (" + visited.size() + "), Klicks: " + clicks);
        for (String l : log) System.out.println(l);
        assertTrue("alle Untermenüs erreicht", visited.size() >= 14);
        assertTrue(visited.toString(), visited.contains("MenuScreen:Wiedergabe & Klang"));
        assertTrue(visited.toString(), visited.contains("MenuScreen:Darstellung"));
        assertTrue(visited.toString(), visited.contains("PodcastSearchScreen:SearchTemplate"));
    }

    @Test
    public void leisteMitUndOhneVideo() throws Exception {
        BrowserScreen bs = new BrowserScreen(ctx);
        Field f = BrowserScreen.class.getDeclaredField("browser");
        f.setAccessible(true);
        BrowserSurface b = (BrowserSurface) f.get(bs);
        assertTrue(bs.onGetTemplate() instanceof NavigationTemplate);
        setField(b, "hasMedia", true);
        setField(b, "mediaPlaying", true);
        // Standard Vollbild: Knöpfe versteckt, nur ⋮
        assertTrue(b.prefs().fullscreen());
        NavigationTemplate n = (NavigationTemplate) bs.onGetTemplate();
        assertEquals("Vollbild versteckt: nur ⋮", 1, n.getActionStrip().getActions().size());
        assertEquals(null, n.getMapActionStrip());
        // Einmal antippen → alle Knöpfe
        bs.onClick(400, 240);
        n = (NavigationTemplate) bs.onGetTemplate();
        assertEquals("Apps Suche ← ⋮", 4, n.getActionStrip().getActions().size());
        assertEquals("⏪ ⏯ ⏩ + Verschieben", 4, n.getMapActionStrip().getActions().size());
        // nach 7 s wieder versteckt
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(8));
        shadowOf(Looper.getMainLooper()).idle();
        n = (NavigationTemplate) bs.onGetTemplate();
        assertEquals(1, n.getActionStrip().getActions().size());
        // Ohne Vollbild: immer alle Knöpfe
        b.prefs().fullscreen(false);
        n = (NavigationTemplate) bs.onGetTemplate();
        assertEquals(4, n.getMapActionStrip().getActions().size());
    }

    @Test
    public void podcastSucheIstNichtZuTief() {
        // Android Auto erlaubt nur wenige Bildschirme übereinander
        sm.push(new BrowserScreen(ctx));
        sm.push(new AppsScreen(ctx, browser));
        sm.push(new PodcastScreen(ctx, browser, 0));
        PodcastSearchScreen search = new PodcastSearchScreen(ctx, browser, null);
        sm.push(search);
        assertTrue("Tiefe " + sm.getStackSize(), sm.getStackSize() <= 5);
        assertTrue(search.onGetTemplate() instanceof SearchTemplate);
    }

    @Test
    public void menueSeitenPassenAufsDisplay() {
        // Jede Seite höchstens so viele Zeilen, wie das Auto zeigt (6 ohne Angabe)
        for (Screen s : new Screen[]{new MenuScreen(ctx, browser), new PodcastScreen(ctx, browser, 0),
                new ParkTimerScreen(ctx, 0), new QueueScreen(ctx, browser, 0)}) {
            ListTemplate t = (ListTemplate) s.onGetTemplate();
            ItemList l = t.getSingleList();
            assertTrue(s.getClass().getSimpleName() + ": " + l.getItems().size(), l.getItems().size() <= 6);
        }
    }

    /** Gibt die JavaScript-Teile für den Browser-Test aus (nur mit PK_DUMP). */
    @Test
    public void javascriptFuerBrowserTest() throws Exception {
        String dir = System.getenv("PK_DUMP");
        if (dir == null) return;
        JSONObject o = new JSONObject();
        for (String n : new String[]{"FIND_MEDIA", "MEDIA_JS", "PLAY_JS", "PAUSE_JS", "TOGGLE_JS", "NEXT_JS",
                "PREV_JS", "VISIBLE_JS", "EME_JS", "AUDIO_JS", "CAPTION_JS", "DATA_SAVER_JS", "KINO_PREP_JS", "KINO_JS"}) {
            Field f = BrowserSurface.class.getDeclaredField(n);
            f.setAccessible(true);
            o.put(n, f.get(null));
        }
        o.put("PODCAST_HTML", Podcasts.html("tone.wav", "Folge 7: Test & </script>", "Testpodcast"));
        java.lang.reflect.Method m = Radio.class.getDeclaredMethod("html", String.class);
        m.setAccessible(true);
        o.put("RADIO_HTML", m.invoke(null, "swr3"));
        java.nio.file.Files.write(java.nio.file.Paths.get(dir, "js.json"),
                o.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
