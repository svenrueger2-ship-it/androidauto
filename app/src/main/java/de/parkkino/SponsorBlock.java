package de.parkkino;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * Holt von der freien SponsorBlock-Datenbank die Abschnitte eines YouTube-Videos, die übersprungen
 * werden können (Sponsor, Eigenwerbung, Intro, Outro, Abo-Aufrufe). Datenschutzfreundlich:
 * Es wird nur der Anfang eines Hash-Werts gesendet, nicht die Video-ID.
 */
final class SponsorBlock {

    private static final String CATEGORIES = "[\"sponsor\",\"selfpromo\",\"interaction\",\"intro\",\"outro\"]";

    private SponsorBlock() { }

    /** Liste von {start, ende} in Sekunden; leer, wenn nichts bekannt ist. Läuft im Hintergrund-Thread. */
    static List<double[]> fetch(String videoId) {
        List<double[]> out = new ArrayList<>();
        HttpURLConnection c = null;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest(videoId.getBytes("UTF-8"));
            String prefix = String.format("%02x%02x", h[0] & 0xff, h[1] & 0xff);
            URL url = new URL("https://sponsor.ajay.app/api/skipSegments/" + prefix
                    + "?categories=" + URLEncoder.encode(CATEGORIES, "UTF-8"));
            c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            if (c.getResponseCode() != 200) return out;
            JSONArray a;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) bo.write(b, 0, n);
                a = new JSONArray(bo.toString("UTF-8"));
            }
            for (int i = 0; i < a.length(); i++) {
                JSONObject v = a.getJSONObject(i);
                if (!videoId.equals(v.optString("videoID"))) continue;
                JSONArray segs = v.optJSONArray("segments");
                if (segs == null) break;
                for (int j = 0; j < segs.length(); j++) {
                    JSONArray seg = segs.getJSONObject(j).optJSONArray("segment");
                    if (seg != null && seg.length() == 2 && seg.getDouble(1) - seg.getDouble(0) > 1) {
                        out.add(new double[]{seg.getDouble(0), seg.getDouble(1)});
                    }
                }
                break;
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.disconnect();
        }
        return out;
    }
}
