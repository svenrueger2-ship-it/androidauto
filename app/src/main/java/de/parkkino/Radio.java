package de.parkkino;

import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

/** Internetradio: eigene Player-Seite im Browser, Sender per Kachel oder Lenkradtaste wechseln. */
final class Radio {

    static final class Station {
        final String id, name, stream;
        final int color;
        Station(String id, String name, String stream, int color) {
            this.id = id; this.name = name; this.stream = stream; this.color = color;
        }
    }

    static final String BASE = "https://radio.parkkino.invalid/";
    static final String SCHEME = "pkradio:";

    static final Station[] ALL = {
            new Station("1live", "1LIVE", "https://wdr-1live-live.icecastssl.wdr.de/wdr/1live/live/mp3/128/stream.mp3", 0xFFE2007A),
            new Station("wdr2", "WDR 2", "https://wdr-wdr2-rheinland.icecastssl.wdr.de/wdr/wdr2/rheinland/mp3/128/stream.mp3", 0xFF00539F),
            new Station("swr3", "SWR3", "https://liveradio.swr.de/sw282p3/swr3/play.mp3", 0xFFF6A800),
            new Station("bayern3", "Bayern 3", "https://dispatcher.rndfnk.com/br/br3/live/mp3/mid", 0xFF0091D2),
            new Station("antenne", "Antenne Bayern", "https://stream.antenne.de/antenne", 0xFFE30613),
            new Station("ndr2", "NDR 2", "https://icecast.ndr.de/ndr/ndr2/niedersachsen/mp3/128/stream.mp3", 0xFF0C3A7D),
            new Station("hr3", "hr3", "https://dispatcher.rndfnk.com/hr/hr3/live/mp3/high", 0xFF009EE0),
            new Station("bigfm", "bigFM", "https://streams.bigfm.de/bigfm-deutschland-128-mp3", 0xFF00A0DC),
            new Station("dlf", "Deutschlandfunk", "https://st01.sslstream.dlf.de/dlf/01/128/mp3/stream.mp3", 0xFF00305E),
    };

    private Radio() { }

    static boolean isRadio(String url) {
        return url != null && (url.startsWith(SCHEME) || url.startsWith(BASE));
    }

    /** Speicherbare Kurzform ("pkradio:1live") einer Player-Adresse. */
    static String persist(String url) {
        if (url == null || !url.startsWith(BASE)) return url;
        int h = url.indexOf('#');
        return SCHEME + (h >= 0 ? url.substring(h + 1) : ALL[0].id);
    }

    static Station byId(String id) {
        for (Station s : ALL) if (s.id.equals(id)) return s;
        return ALL[0];
    }

    static void load(WebView w, String url) {
        String id = url.startsWith(SCHEME) ? url.substring(SCHEME.length()) : persist(url).substring(SCHEME.length());
        Station st = byId(id);
        w.loadDataWithBaseURL(BASE + "#" + st.id, html(st.id), "text/html", "utf-8", BASE + "#" + st.id);
    }

    private static String html(String startId) {
        JSONArray a = new JSONArray();
        try {
            for (Station s : ALL) {
                a.put(new JSONObject().put("id", s.id).put("n", s.name).put("u", s.stream)
                        .put("c", String.format("#%06X", s.color & 0xFFFFFF)));
            }
        } catch (Exception ignored) { }
        return "<!DOCTYPE html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<meta name='color-scheme' content='dark'><title>Radio</title><style>"
                + "body{margin:0;min-height:100vh;box-sizing:border-box;color:#f2f2f7;font-family:sans-serif;padding:24px;"
                + "background:linear-gradient(160deg,#0b1440,#3a1670 60%,#7b1e7a)}"
                + "#top{display:flex;align-items:center;gap:24px;margin-bottom:24px}"
                + "#pp{width:96px;height:96px;border-radius:50%;border:0;background:linear-gradient(135deg,#ff2e63,#b5179e);color:#fff;font-size:44px}"
                + "#name{font-size:40px;font-weight:bold}#st{color:#d0c8e8;font-size:20px;margin-top:6px}"
                + "#list{display:grid;grid-template-columns:repeat(auto-fill,minmax(180px,1fr));gap:12px}"
                + "#list button{height:72px;border:0;border-radius:14px;color:#fff;font-size:20px;font-weight:bold}"
                + "#list button.on{outline:4px solid #fff}"
                + "a{color:#ffb3c7;font-size:18px;display:inline-block;margin-top:22px}"
                + "</style></head><body><div id='top'><button id='pp'>❚❚</button><div><div id='name'></div>"
                + "<div id='st'>Verbinde …</div></div></div><div id='list'></div>"
                + "<a href='https://www.radio.de/'>Mehr Sender auf radio.de →</a>"
                + "<audio id='au' autoplay></audio><script>"
                + "var S=" + a + ",cur=0,au=document.getElementById('au'),st=document.getElementById('st'),"
                + "pp=document.getElementById('pp');"
                + "function show(){document.querySelectorAll('#list button').forEach(function(b,i){"
                + "b.className=i==cur?'on':''});}"
                + "function tune(i){cur=(i+S.length)%S.length;var s=S[cur];"
                + "document.getElementById('name').textContent=s.n;document.title=s.n+' – Radio';"
                + "st.textContent='Verbinde …';au.src=s.u;au.play().catch(function(){});"
                + "history.replaceState(null,'','#'+s.id);show();}"
                + "S.forEach(function(s,i){var b=document.createElement('button');b.textContent=s.n;"
                + "b.style.background=s.c;b.onclick=function(){tune(i)};document.getElementById('list').appendChild(b);});"
                + "au.onplaying=function(){st.textContent='Läuft';pp.textContent='❚❚'};"
                + "au.onpause=function(){st.textContent='Pausiert';pp.textContent='▶'};"
                + "au.onwaiting=function(){st.textContent='Lädt …'};"
                + "au.onerror=function(){st.textContent='Sender gerade nicht erreichbar – anderen wählen'};"
                + "pp.onclick=function(){if(au.paused)au.play();else au.pause();};"
                + "window.__pkNext=function(){tune(cur+1)};window.__pkPrev=function(){tune(cur-1)};"
                + "var id=" + JSONObject.quote(startId) + ";S.forEach(function(s,i){if(s.id==id)cur=i});tune(cur);"
                + "</script></body></html>";
    }
}
