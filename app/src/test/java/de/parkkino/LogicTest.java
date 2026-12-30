package de.parkkino;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Reine Logik: Podcasts (RSS, Suche, Player-Adresse), Datenzähler, Parkuhr-Texte. */
@RunWith(RobolectricTestRunner.class)
public class LogicTest {

    private static final String RSS = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<rss version=\"2.0\" xmlns:itunes=\"http://www.itunes.com/dtds/podcast-1.0.dtd\">"
            + "<channel><title>Test &amp; Talk</title><image><title>Bild</title><url>https://x/y.jpg</url></image>"
            + "<item><title><![CDATA[Folge 2: Neues </script><b>]]></title>"
            + "<pubDate>Tue, 08 Dec 2026 06:00:00 +0100</pubDate><itunes:duration>1:02:03</itunes:duration>"
            + "<enclosure url=\"http://cdn.example.com/2.mp3\" type=\"audio/mpeg\" length=\"1\"/></item>"
            + "<item><title>Ohne Audio</title><link>https://example.com</link></item>"
            + "<item><title>Folge 1\n   mit   Umbruch</title><enclosure url=\"https://cdn.example.com/1.mp3\" "
            + "type=\"audio/mpeg\"/><itunes:duration>3600</itunes:duration>"
            + "<description><p>HTML <b>im</b> Text</p></description></item>"
            + "<item><title>Bild-Anhang</title><enclosure url=\"https://cdn.example.com/a.jpg\" type=\"image/jpeg\"/></item>"
            + "</channel></rss>";

    private Podcasts.Feed parse(String xml, int max) throws Exception {
        return Podcasts.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), max);
    }

    @Test
    public void rssWirdGelesen() throws Exception {
        Podcasts.Feed f = parse(RSS, 40);
        assertEquals("Test & Talk", f.title);
        assertEquals("nur Folgen mit Audio", 2, f.episodes.size());
        Podcasts.Episode e = f.episodes.get(0);
        assertEquals("Folge 2: Neues </script><b>", e.title);
        assertEquals("http://cdn.example.com/2.mp3", e.audio);
        assertEquals("62 Min.", e.duration);
        assertEquals("08.12.2026", e.date);
        assertEquals("Folge 1 mit Umbruch", f.episodes.get(1).title);
        assertEquals("60 Min.", f.episodes.get(1).duration);
        assertEquals("", f.episodes.get(1).date);
    }

    @Test
    public void rssHoertNachMaxAuf() throws Exception {
        assertEquals(1, parse(RSS, 1).episodes.size());
    }

    @Test
    public void rssMitHtmlZeichenStuerztNichtAb() throws Exception {
        // &nbsp; ist in XML nicht erlaubt, kommt in echten Feeds aber vor
        String bad = RSS.replace("<title>Ohne Audio</title>", "<title>Ohne&nbsp;Audio</title>");
        Podcasts.Feed f = parse(bad, 40);
        assertEquals(2, f.episodes.size());
    }

    @Test
    public void suchergebnisse() throws Exception {
        String json = "{\"resultCount\":3,\"results\":["
                + "{\"collectionName\":\"Nachrichten kompakt\",\"artistName\":\"Sender\",\"feedUrl\":\"https://a/feed\"},"
                + "{\"collectionName\":\"Ohne Feed\",\"artistName\":\"X\"},"
                + "{\"collectionName\":\"Zweiter\",\"feedUrl\":\"https://b/feed\"}]}";
        List<Podcasts.Show> r = Podcasts.parseSearch(json);
        assertEquals(2, r.size());
        assertEquals("Nachrichten kompakt", r.get(0).name);
        assertEquals("Sender", r.get(0).author);
        assertEquals("", r.get(1).author);
        assertEquals(0, Podcasts.parseSearch("{\"resultCount\":0}").size());
    }

    @Test
    public void playerAdresseHinUndZurueck() {
        String url = Podcasts.playerUrl("http://cdn.example.com/a b.mp3?x=1&y=2", "Folge & mehr #1", "Show ü");
        assertTrue(Podcasts.isPodcast(url));
        Map<String, String> p = Podcasts.params(url);
        assertEquals("https://cdn.example.com/a b.mp3?x=1&y=2", p.get("u"));
        assertEquals("Folge & mehr #1", p.get("t"));
        assertEquals("Show ü", p.get("s"));
        assertFalse(url.contains("#"));       // # würde den Schlüssel fürs Weiterhören abschneiden
    }

    @Test
    public void playerSeiteIstSicher() {
        String h = Podcasts.html("https://a/x.mp3", "Böse </script><script>alert(1)</script>", "S");
        int first = h.indexOf("</script>");
        assertEquals("nur das echte Ende des Skripts", first, h.lastIndexOf("</script>"));
    }

    @Test
    public void dauerUndDatum() {
        assertEquals("62 Min.", Podcasts.shortDuration("1:02:03"));
        assertEquals("62 Min.", Podcasts.shortDuration("62:03"));
        assertEquals("1 Min.", Podcasts.shortDuration("20"));
        assertEquals("", Podcasts.shortDuration("abc"));
        assertEquals("", Podcasts.shortDuration(null));
        assertEquals("01.12.2026", Podcasts.shortDate("Tue, 1 Dec 2026 06:00:00 GMT"));
        assertEquals("", Podcasts.shortDate(null));
        assertEquals("https://a/b", Podcasts.secure("http://a/b"));
    }

    @Test
    public void parkuhrTexte() {
        assertEquals("30 Minuten", ParkTimerScreen.label(30));
        assertEquals("1 Stunde", ParkTimerScreen.label(60));
        assertEquals("1,5 Stunden", ParkTimerScreen.label(90));
        assertEquals("3 Stunden", ParkTimerScreen.label(180));
    }

    @Test
    public void nachtmodusSpringtNichtBeiTunnel() {
        BrowserSurface.NightDelay n = new BrowserSurface.NightDelay();
        boolean dark = false;
        long t = 1_000_000;
        // Kurzer Tunnel (40 s Licht an) → Seite bleibt hell
        for (long s = 0; s <= 40; s++) {
            if (n.settled(true, dark, t + s * 1000)) dark = true;
        }
        if (n.settled(false, dark, t + 41_000)) dark = false;
        assertFalse(dark);
        // Abends dauerhaft Nacht → nach einer Minute dunkel
        t += 100_000;
        for (long s = 0; s <= 59; s++) assertFalse(n.settled(true, dark, t + s * 1000));
        assertTrue(n.settled(true, dark, t + 60_000));
        dark = true;
        // Kurz hell (Laterne, 5 s) → bleibt dunkel; erst 20 s Tag schalten zurück
        for (long s = 61; s <= 65; s++) assertFalse(n.settled(false, dark, t + s * 1000));
        assertFalse(n.settled(true, dark, t + 66_000));
        for (long s = 67; s < 87; s++) assertFalse(n.settled(false, dark, t + s * 1000));
        assertTrue(n.settled(false, dark, t + 87_000));
    }

    @Test
    public void kinoHomeTexte() {
        assertEquals("Guten Morgen", BrowserSurface.greeting(7));
        assertEquals("Mahlzeit", BrowserSurface.greeting(12));
        assertEquals("Guten Abend", BrowserSurface.greeting(20));
        assertEquals("Gute Nacht", BrowserSurface.greeting(2));
        assertEquals("25 Min.", BrowserSurface.remaining(1476));
        assertEquals("1 Std. 05 Min.", BrowserSurface.remaining(3900));
        assertEquals("1 Min.", BrowserSurface.remaining(5));
        // Titelbild gehört nur zur Seite, für die es gemerkt wurde
        Prefs p = new Prefs(androidx.test.core.app.ApplicationProvider.getApplicationContext());
        p.lastCover("https://www.ardmediathek.de/video/x", "https://img.example/x.jpg");
        assertEquals("https://img.example/x.jpg", p.lastCoverFor("https://www.ardmediathek.de/video/x"));
        assertEquals(null, p.lastCoverFor("https://www.zdf.de/y"));
        p.resumeLength("yt:abc", 2710);
        assertEquals(2710, p.resumeLength("yt:abc"), 0.01);
    }
}
