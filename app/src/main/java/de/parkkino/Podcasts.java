package de.parkkino;

import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Podcasts: Suche (Apple-Podcast-Verzeichnis), RSS-Folgen laden, eigener Player im Browser. */
final class Podcasts {

    static final String BASE = "https://podcast.parkkino.invalid/";
    private static final String UA = "ParkKino/3.0 (Android)";
    static final int MAX_EPISODES = 40;

    static final class Show {
        final String name, author, feed;
        Show(String name, String author, String feed) { this.name = name; this.author = author; this.feed = feed; }
    }

    static final class Episode {
        final String title, audio, date, duration;
        Episode(String title, String audio, String date, String duration) {
            this.title = title; this.audio = audio; this.date = date; this.duration = duration;
        }
    }

    static final class Feed {
        String title;
        final List<Episode> episodes = new ArrayList<>();
    }

    private Podcasts() { }

    // ---------------- Netz ----------------

    /** http → https: Android lässt unverschlüsselte Verbindungen nicht zu. */
    static String secure(String url) {
        if (url == null) return null;
        url = url.trim();
        return url.startsWith("http://") ? "https://" + url.substring(7) : url;
    }

    private static InputStream open(String url) throws IOException {
        url = secure(url);
        for (int i = 0; i < 6; i++) {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(10_000);
            c.setReadTimeout(15_000);
            c.setRequestProperty("User-Agent", UA);
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("Weiterleitung ohne Ziel");
                url = secure(new URL(new URL(url), loc).toString());
                continue;
            }
            if (code != 200) {
                c.disconnect();
                throw new IOException("HTTP " + code);
            }
            return c.getInputStream();
        }
        throw new IOException("Zu viele Weiterleitungen");
    }

    private static String read(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0 && out.size() < max) out.write(buf, 0, n);
        return out.toString("UTF-8");
    }

    // ---------------- Suche ----------------

    /** Sucht Podcasts im Apple-Podcast-Verzeichnis (frei, ohne Konto). Läuft im Hintergrund aufrufen. */
    static List<Show> search(String term) throws Exception {
        String url = "https://itunes.apple.com/search?media=podcast&entity=podcast&country=de&limit=20&term="
                + URLEncoder.encode(term.trim(), "UTF-8");
        try (InputStream in = open(url)) {
            return parseSearch(read(in, 2_000_000));
        }
    }

    static List<Show> parseSearch(String json) throws Exception {
        List<Show> out = new ArrayList<>();
        JSONArray a = new JSONObject(json).optJSONArray("results");
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            String feed = o.optString("feedUrl", "");
            String name = o.optString("collectionName", "");
            if (feed.isEmpty() || name.isEmpty()) continue;
            out.add(new Show(name, o.optString("artistName", ""), feed));
        }
        return out;
    }

    // ---------------- RSS ----------------

    private static final Map<String, Feed> CACHE = new HashMap<>();
    private static final Map<String, Long> CACHE_AT = new HashMap<>();

    /** Lädt die neuesten Folgen (max. 40); 5 Minuten zwischengespeichert. */
    static Feed load(String feedUrl) throws Exception {
        synchronized (CACHE) {
            Long at = CACHE_AT.get(feedUrl);
            if (at != null && System.currentTimeMillis() - at < 5 * 60_000) return CACHE.get(feedUrl);
        }
        Feed f;
        try (InputStream in = open(feedUrl)) {
            f = parse(in, MAX_EPISODES);
        }
        synchronized (CACHE) {
            CACHE.put(feedUrl, f);
            CACHE_AT.put(feedUrl, System.currentTimeMillis());
        }
        return f;
    }

    static Feed parse(InputStream in, int max) throws Exception {
        XmlPullParserFactory fac = XmlPullParserFactory.newInstance();
        fac.setNamespaceAware(false);
        XmlPullParser x = fac.newPullParser();
        try {   // unbekannte HTML-Zeichen wie &nbsp; nicht als Fehler werten
            x.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true);
        } catch (Exception ignored) { }
        x.setInput(in, null);
        Feed feed = new Feed();
        boolean inItem = false;
        String title = null, audio = null, date = null, dur = null;
        int ev;
        while ((ev = x.next()) != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                String n = x.getName();
                if ("item".equals(n)) {
                    inItem = true;
                    title = audio = date = dur = null;
                } else if (inItem) {
                    if ("title".equals(n) && title == null) title = text(x);
                    else if ("enclosure".equals(n) && audio == null) {
                        String u = x.getAttributeValue(null, "url");
                        String t = x.getAttributeValue(null, "type");
                        if (u != null && !u.isEmpty() && (t == null || t.startsWith("audio") || t.startsWith("video"))) {
                            audio = u;
                        }
                    } else if ("pubDate".equals(n)) date = text(x);
                    else if ("itunes:duration".equals(n)) dur = text(x);
                } else if ("title".equals(n) && feed.title == null && x.getDepth() <= 3) {
                    feed.title = clean(text(x));
                }
            } else if (ev == XmlPullParser.END_TAG && "item".equals(x.getName())) {
                inItem = false;
                if (audio != null) {
                    feed.episodes.add(new Episode(title == null ? "Folge" : clean(title), audio,
                            shortDate(date), shortDuration(dur)));
                    if (feed.episodes.size() >= max) break;
                }
            }
        }
        return feed;
    }

    /** Text eines Elements, auch wenn es (fälschlich) weitere Elemente enthält. */
    private static String text(XmlPullParser x) throws Exception {
        StringBuilder sb = new StringBuilder();
        int depth = 1;
        while (depth > 0) {
            int ev = x.next();
            if (ev == XmlPullParser.TEXT || ev == XmlPullParser.CDSECT) sb.append(x.getText());
            else if (ev == XmlPullParser.START_TAG) depth++;
            else if (ev == XmlPullParser.END_TAG) depth--;
            else if (ev == XmlPullParser.END_DOCUMENT) break;
        }
        return sb.toString();
    }

    static String clean(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }

    static String shortDate(String rfc) {
        if (rfc == null || rfc.trim().isEmpty()) return "";
        String r = rfc.trim();
        String[] patterns = {"EEE, dd MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm:ss Z",
                "EEE, dd MMM yyyy HH:mm:ss zzz", "EEE, d MMM yyyy HH:mm zzz", "dd MMM yyyy HH:mm:ss Z"};
        for (String p : patterns) {
            try {
                SimpleDateFormat in = new SimpleDateFormat(p, Locale.US);
                in.setLenient(true);
                java.util.Date d = in.parse(r);
                if (d != null) return new SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY).format(d);
            } catch (Exception ignored) { }
        }
        return r.length() > 16 ? r.substring(0, 16) : r;
    }

    /** "3600" / "1:02:03" / "62:03" → "62 Min." */
    static String shortDuration(String d) {
        if (d == null) return "";
        d = d.trim();
        if (d.isEmpty()) return "";
        try {
            long sec;
            if (d.contains(":")) {
                sec = 0;
                for (String part : d.split(":")) sec = sec * 60 + Long.parseLong(part.trim().split("\\.")[0]);
            } else {
                sec = Long.parseLong(d.split("\\.")[0]);
            }
            if (sec <= 0) return "";
            return Math.max(1, Math.round(sec / 60.0)) + " Min.";
        } catch (Exception e) {
            return "";
        }
    }

    // ---------------- Player ----------------

    static boolean isPodcast(String url) {
        return url != null && url.startsWith(BASE);
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    /** Adresse der Player-Seite – enthält alles, um die Folge später wieder zu öffnen. */
    static String playerUrl(String audio, String title, String show) {
        return BASE + "play?u=" + enc(secure(audio)) + "&t=" + enc(title) + "&s=" + enc(show);
    }

    static Map<String, String> params(String url) {
        Map<String, String> out = new HashMap<>();
        int q = url.indexOf('?');
        if (q < 0) return out;
        String query = url.substring(q + 1);
        int h = query.indexOf('#');
        if (h >= 0) query = query.substring(0, h);
        for (String kv : query.split("&")) {
            int e = kv.indexOf('=');
            if (e <= 0) continue;
            try {
                out.put(kv.substring(0, e), URLDecoder.decode(kv.substring(e + 1), "UTF-8"));
            } catch (Exception ignored) { }
        }
        return out;
    }

    static void load(WebView w, String url) {
        Map<String, String> p = params(url);
        w.loadDataWithBaseURL(url, html(p.get("u"), p.get("t"), p.get("s")), "text/html", "utf-8", url);
    }

    /** JSON-Text, der sicher in einem script-Block steht. */
    private static String js(String s) {
        return JSONObject.quote(s == null ? "" : s).replace("</", "<\\/");
    }

    static String html(String audio, String title, String show) {
        return "<!DOCTYPE html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<meta name='color-scheme' content='dark'><title>Podcast</title><style>"
                + "body{margin:0;min-height:100vh;box-sizing:border-box;padding:24px;color:#fff;font-family:sans-serif;"
                + "background:linear-gradient(160deg,#0b1440,#3a1670 60%,#7b1e7a)}"
                + "#show{color:#ffb3c7;font-size:20px}#ti{font-size:30px;font-weight:bold;margin:8px 0 22px;line-height:1.2}"
                + "#row{display:flex;align-items:center;gap:22px}button{border:0;color:#fff;border-radius:50%}"
                + "#pp{width:104px;height:104px;font-size:44px;background:linear-gradient(135deg,#ff2e63,#b5179e)}"
                + ".sk{width:84px;height:84px;font-size:22px;font-weight:bold;background:rgba(255,255,255,.16)}"
                + "#bar{width:100%;margin-top:26px;accent-color:#ff2e63;height:30px}"
                + "#tm{display:flex;justify-content:space-between;color:#ddd;font-size:18px}"
                + "#st{color:#ddd;font-size:18px;margin-top:10px}"
                + "</style></head><body><div id='show'></div><div id='ti'></div>"
                + "<div id='row'><button class='sk' id='bk'>−15</button><button id='pp'>▶</button>"
                + "<button class='sk' id='fw'>+30</button></div>"
                + "<input type='range' id='bar' min='0' max='1000' value='0'>"
                + "<div id='tm'><span id='cu'>0:00</span><span id='du'>–:–</span></div><div id='st'>Lädt …</div>"
                + "<audio id='au' preload='auto' autoplay></audio><script>"
                + "var $=function(i){return document.getElementById(i)},au=$('au'),st=$('st'),pp=$('pp'),bar=$('bar'),drag=false;"
                + "var T=" + js(title) + ",S=" + js(show) + ";"
                + "$('ti').textContent=T||'Folge';$('show').textContent=S;document.title=(T||'Podcast');"
                + "function fm(s){if(!isFinite(s))return '–:–';s=Math.floor(s);var h=Math.floor(s/3600),"
                + "m=Math.floor(s%3600/60),x=s%60;return (h?h+':'+(m<10?'0':''):'')+m+':'+(x<10?'0':'')+x}"
                + "au.ontimeupdate=function(){$('cu').textContent=fm(au.currentTime);$('du').textContent=fm(au.duration);"
                + "if(!drag&&au.duration>0)bar.value=Math.round(au.currentTime/au.duration*1000)};"
                + "bar.oninput=function(){drag=true};"
                + "bar.onchange=function(){if(au.duration>0)au.currentTime=bar.value/1000*au.duration;drag=false};"
                + "au.onplaying=function(){st.textContent='Läuft';pp.textContent='❚❚'};"
                + "au.onpause=function(){st.textContent='Pausiert';pp.textContent='▶'};"
                + "au.onwaiting=function(){st.textContent='Lädt …'};"
                + "au.onended=function(){st.textContent='Zu Ende';pp.textContent='▶'};"
                + "au.onerror=function(){st.textContent='Folge lässt sich gerade nicht laden'};"
                + "pp.onclick=function(){if(au.paused)au.play();else au.pause()};"
                + "$('bk').onclick=function(){au.currentTime=Math.max(0,au.currentTime-15)};"
                + "$('fw').onclick=function(){au.currentTime=au.currentTime+30};"
                + "window.__pkNext=function(){au.currentTime=au.currentTime+30};"
                + "window.__pkPrev=function(){au.currentTime=Math.max(0,au.currentTime-15)};"
                + "au.src=" + js(audio) + ";au.play().catch(function(){});"
                + "</script></body></html>";
    }
}
