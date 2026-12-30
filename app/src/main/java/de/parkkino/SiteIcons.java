package de.parkkino;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Echte App-Symbole: lädt einmalig das Symbol der Webseite (apple-touch-icon / favicon) – genau wie
 * ein Browser – und speichert es im App-Speicher. Bis es da ist, gibt es die Buchstaben-Kachel.
 */
final class SiteIcons {

    static final int SIZE = 128;
    private static final long RETRY_MS = 2 * 3600_000L;
    private static final int MAX_BYTES = 1_500_000;
    private static final String UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36";

    private static final Map<String, Bitmap> MEM = new HashMap<>();
    private static final Set<String> RUNNING = new HashSet<>();
    private static final Map<String, List<Runnable>> WAITING = new HashMap<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private SiteIcons() { }

    /** Schlüssel je Seite: Host ohne www./m. – m.youtube.com und youtube.com teilen ein Symbol. */
    static String key(String url) {
        if (url == null) return null;
        String host = Uri.parse(url).getHost();
        if (host == null || host.isEmpty()) return null;
        host = host.toLowerCase(java.util.Locale.ROOT);
        for (String p : new String[]{"www.", "m.", "mobile."}) {
            if (host.startsWith(p) && host.indexOf('.', p.length()) > 0) { host = host.substring(p.length()); break; }
        }
        return host.replaceAll("[^a-z0-9.-]", "_");
    }

    private static File dir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "icons");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** Fertiges Symbol aus Speicher/Datei – oder null. Läuft schnell, ohne Netz. */
    static synchronized Bitmap cached(Context ctx, String url) {
        String k = key(url);
        if (k == null) return null;
        Bitmap b = MEM.get(k);
        if (b != null) return b;
        File f = new File(dir(ctx), k + ".png");
        if (!f.isFile()) return null;
        b = BitmapFactory.decodeFile(f.getPath());
        if (b != null) MEM.put(k, b);
        return b;
    }

    /**
     * Holt das Symbol im Hintergrund, falls noch nicht da. {@code done} läuft auf dem Haupt-Thread,
     * aber nur, wenn wirklich ein neues Symbol gespeichert wurde.
     */
    static void fetch(Context ctx, String url, Runnable done) {
        final String k = key(url);
        if (k == null || cached(ctx, url) != null) return;
        final Context app = ctx.getApplicationContext();
        final File fail = new File(dir(app), k + ".fail");
        if (fail.isFile() && System.currentTimeMillis() - fail.lastModified() < RETRY_MS) return;
        synchronized (SiteIcons.class) {
            if (done != null) {
                List<Runnable> l = WAITING.get(k);
                if (l == null) { l = new ArrayList<>(); WAITING.put(k, l); }
                l.add(done);
            }
            if (!RUNNING.add(k)) return;
        }
        POOL.execute(() -> {
            Bitmap best = null;
            try {
                best = download(url);
            } catch (Throwable ignored) {
                // offline o. ä. – später erneut
            }
            boolean ok = false;
            if (best != null) {
                Bitmap norm = normalize(best);
                try (FileOutputStream out = new FileOutputStream(new File(dir(app), k + ".png"))) {
                    norm.compress(Bitmap.CompressFormat.PNG, 100, out);
                    synchronized (SiteIcons.class) { MEM.put(k, norm); }
                    //noinspection ResultOfMethodCallIgnored
                    fail.delete();
                    ok = true;
                } catch (Exception ignored) {
                    // Speicher voll – nicht schlimm
                }
            } else {
                try { new FileOutputStream(fail).close(); } catch (Exception ignored) { }
            }
            final List<Runnable> waiting;
            synchronized (SiteIcons.class) {
                RUNNING.remove(k);
                waiting = WAITING.remove(k);
            }
            if (ok && waiting != null) {
                MAIN.post(() -> { for (Runnable r : waiting) r.run(); });
            }
        });
    }

    // ---------------- Vorschau- und Titelbilder ----------------

    private static final int THUMB_W = 480;                 // reicht fürs Sperrbild, spart Speicher
    private static final int MAX_COVER_BYTES = 4_000_000;
    @SuppressWarnings("serial")
    private static final Map<String, Bitmap> THUMBS = new java.util.LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) { return size() > 24; }
    };
    private static final Pattern YT_ID = Pattern.compile(
            "(?:[?&]v=|youtu\\.be/|/shorts/|/embed/|/live/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])");

    /** YouTube-Video-ID aus einer Adresse – oder null. */
    static String youtubeId(String url) {
        if (url == null) return null;
        String k = key(url);
        if (k == null || !(k.equals("youtube.com") || k.equals("youtu.be") || k.equals("music.youtube.com"))) return null;
        Matcher m = YT_ID.matcher(url);
        return m.find() ? m.group(1) : null;
    }

    /** Dateiname fürs Titelbild einer anderen Seite (nur https) – oder null. */
    static String coverId(String imageUrl) {
        if (imageUrl == null || !imageUrl.startsWith("https://") || imageUrl.length() > 2000) return null;
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-1").digest(imageUrl.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder("c_");
            for (int i = 0; i < 10; i++) sb.append(String.format(java.util.Locale.ROOT, "%02x", h[i]));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static File thumbDir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "thumbs");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** Gespeichertes Vorschaubild zum YouTube-Video – oder null. */
    static Bitmap thumb(Context ctx, String url) {
        String id = youtubeId(url);
        return id == null ? null : stored(ctx, id);
    }

    /** Gespeichertes Titelbild (Bild der Sendung, Cover …) – oder null. */
    static Bitmap cover(Context ctx, String imageUrl) {
        String id = coverId(imageUrl);
        return id == null ? null : stored(ctx, id);
    }

    private static synchronized Bitmap stored(Context ctx, String id) {
        Bitmap b = THUMBS.get(id);
        if (b != null) return b;
        File f = new File(thumbDir(ctx), id + ".jpg");
        if (!f.isFile()) return null;
        b = BitmapFactory.decodeFile(f.getPath());
        if (b != null) THUMBS.put(id, b);
        return b;
    }

    /** Lädt das Vorschaubild (320×180) im Hintergrund; {@code done} läuft danach auf dem Haupt-Thread. */
    static void fetchThumb(Context ctx, String url, Runnable done) {
        String id = youtubeId(url);
        if (id == null) return;
        fetchImage(ctx, id, "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg", MAX_BYTES, done);
    }

    /** Lädt das Titelbild der Seite im Hintergrund; {@code done} läuft danach auf dem Haupt-Thread. */
    static void fetchCover(Context ctx, String imageUrl, Runnable done) {
        String id = coverId(imageUrl);
        if (id == null) return;
        fetchImage(ctx, id, imageUrl, MAX_COVER_BYTES, done);
    }

    private static void fetchImage(Context ctx, final String id, final String src, final int max, Runnable done) {
        if (stored(ctx, id) != null) return;
        final Context app = ctx.getApplicationContext();
        final File fail = new File(thumbDir(app), id + ".fail");
        if (fail.isFile() && System.currentTimeMillis() - fail.lastModified() < RETRY_MS) return;
        final String k = "img:" + id;
        synchronized (SiteIcons.class) {
            if (done != null) {
                List<Runnable> l = WAITING.get(k);
                if (l == null) { l = new ArrayList<>(); WAITING.put(k, l); }
                l.add(done);
            }
            if (!RUNNING.add(k)) return;
        }
        POOL.execute(() -> {
            boolean ok = false;
            try {
                byte[] data = get(src, max);
                Bitmap b = shrink(data, THUMB_W);
                if (b != null) {
                    try (FileOutputStream out = new FileOutputStream(new File(thumbDir(app), id + ".jpg"))) {
                        b.compress(Bitmap.CompressFormat.JPEG, 85, out);
                    }
                    synchronized (SiteIcons.class) { THUMBS.put(id, b); }
                    ok = true;
                }
            } catch (Throwable ignored) {
                // offline – später erneut
            }
            if (!ok) {
                try { new FileOutputStream(fail).close(); } catch (Exception ignored) { }
            }
            final List<Runnable> waiting;
            synchronized (SiteIcons.class) {
                RUNNING.remove(k);
                waiting = WAITING.remove(k);
            }
            if (ok && waiting != null) MAIN.post(() -> { for (Runnable r : waiting) r.run(); });
        });
    }

    /** Bild dekodieren und auf höchstens {@code maxW} Pixel Breite verkleinern. */
    static Bitmap shrink(byte[] data, int maxW) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int sample = 1;
        while (o.outWidth / (sample * 2) >= maxW) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o2);
        if (b == null || b.getWidth() <= maxW) return b;
        int h = Math.max(1, Math.round(b.getHeight() * (maxW / (float) b.getWidth())));
        return Bitmap.createScaledBitmap(b, maxW, h, true);
    }

    private static final Pattern LINK = Pattern.compile("<link\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR = Pattern.compile(
            "([a-zA-Z-]+)\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)");

    /** Sucht die Symbol-Adressen der Seite (größte zuerst) und lädt die erste brauchbare. */
    static Bitmap download(String pageUrl) throws Exception {
        URL page = new URL(pageUrl);
        List<String> cands = new ArrayList<>();
        try {
            byte[] html = get(pageUrl, 400_000);
            cands.addAll(parseIcons(new String(html, "UTF-8"), pageUrl));
        } catch (Exception ignored) {
            // Seite nicht lesbar – Standard-Adressen probieren
        }
        String root = page.getProtocol() + "://" + page.getHost();
        cands.add(root + "/apple-touch-icon.png");
        cands.add(root + "/apple-touch-icon-precomposed.png");
        cands.add(root + "/favicon.ico");
        Bitmap best = null;
        Set<String> tried = new HashSet<>();
        for (String c : cands) {
            if (!tried.add(c)) continue;
            try {
                byte[] data = get(c, MAX_BYTES);
                Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length);
                if (b == null) continue;
                if (best == null || b.getWidth() > best.getWidth()) best = b;
                if (best.getWidth() >= 96) break;          // groß genug
            } catch (Exception ignored) {
                // nächste Adresse
            }
            if (tried.size() >= 6) break;
        }
        return best != null && best.getWidth() >= 16 ? best : null;
    }

    /** Liest {@code <link rel="…icon…">} aus dem HTML; Reihenfolge: apple-touch-icon, dann nach Größe. */
    static List<String> parseIcons(String html, String base) {
        List<Object[]> found = new ArrayList<>();
        Matcher m = LINK.matcher(html);
        while (m.find()) {
            Map<String, String> a = new HashMap<>();
            Matcher am = ATTR.matcher(m.group());
            while (am.find()) {
                String v = am.group(2);
                if (v.startsWith("\"") || v.startsWith("'")) v = v.substring(1, v.length() - 1);
                a.put(am.group(1).toLowerCase(java.util.Locale.ROOT), v);
            }
            String rel = a.get("rel"), href = a.get("href");
            if (rel == null || href == null) continue;
            rel = rel.toLowerCase(java.util.Locale.ROOT);
            if (!rel.contains("icon") || rel.contains("mask")) continue;
            String low = href.toLowerCase(java.util.Locale.ROOT);
            if (low.endsWith(".svg") || low.startsWith("data:") || "image/svg+xml".equals(a.get("type"))) continue;
            int size = 0;
            String sizes = a.get("sizes");
            if (sizes != null) {
                Matcher sm = Pattern.compile("(\\d+)x\\d+").matcher(sizes);
                while (sm.find()) size = Math.max(size, Integer.parseInt(sm.group(1)));
            }
            if (rel.contains("apple-touch-icon") && size == 0) size = 180;
            if (size > 512) size = 1;                        // riesige Bilder zuletzt
            try {
                found.add(new Object[]{new URL(new URL(base), href.replace("&amp;", "&")).toString(), size});
            } catch (Exception ignored) {
                // kaputte Adresse
            }
        }
        java.util.Collections.sort(found, (x, y) -> Integer.compare((Integer) y[1], (Integer) x[1]));
        List<String> out = new ArrayList<>();
        for (Object[] o : found) out.add((String) o[0]);
        return out;
    }

    private static byte[] get(String url, int max) throws Exception {
        String u = url;
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(10000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept-Language", "de-DE,de;q=0.9");
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new java.io.IOException("redirect");
                u = new URL(new URL(u), loc).toString();
                if (!u.startsWith("https://")) throw new java.io.IOException("not https");
                continue;
            }
            if (code != 200) { c.disconnect(); throw new java.io.IOException("HTTP " + code); }
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > max) break;
                }
                return out.toByteArray();
            } finally {
                c.disconnect();
            }
        }
        throw new java.io.IOException("too many redirects");
    }

    /** Auf SIZE×SIZE bringen (quadratisch, mittig). */
    private static Bitmap normalize(Bitmap src) {
        Bitmap out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        int s = Math.min(src.getWidth(), src.getHeight());
        android.graphics.Rect from = new android.graphics.Rect((src.getWidth() - s) / 2, (src.getHeight() - s) / 2,
                (src.getWidth() - s) / 2 + s, (src.getHeight() - s) / 2 + s);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(src, from, new RectF(0, 0, SIZE, SIZE), p);
        return out;
    }

    /** Hat das Symbol eine eigene volle Fläche (Ecken deckend)? Dann füllt es die Kachel ganz aus. */
    static boolean fullBleed(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight(), opaque = 0;
        int[][] pts = {{w / 10, h / 10}, {w - 1 - w / 10, h / 10}, {w / 10, h - 1 - h / 10}, {w - 1 - w / 10, h - 1 - h / 10}};
        for (int[] p : pts) if (Color.alpha(b.getPixel(p[0], p[1])) > 200) opaque++;
        return opaque >= 3;
    }

    /**
     * Die fertige Kachel: echtes Symbol als abgerundetes Quadrat – oder, solange keins da ist,
     * die Buchstaben-Kachel in der Markenfarbe.
     */
    static Bitmap tile(String name, int color, Bitmap icon) {
        int size = SIZE;
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        RectF r = new RectF(4, 4, size - 4, size - 4);
        float rad = 30;
        if (icon != null) {
            Path clip = new Path();
            clip.addRoundRect(r, rad, rad, Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            if (fullBleed(icon)) {
                c.drawBitmap(icon, null, r, p);
            } else {
                // Logo ohne eigenen Hintergrund: hell hinterlegen, damit es auf jeder Farbe gut aussieht
                p.setColor(0xFFF7F7FA);
                c.drawRect(r, p);
                float in = size * 0.18f;
                c.drawBitmap(icon, null, new RectF(in, in, size - in, size - in), p);
            }
            c.restore();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2f);
            p.setColor(0x33FFFFFF);
            c.drawRoundRect(r, rad, rad, p);
            return b;
        }
        p.setShader(new android.graphics.LinearGradient(0, 0, size, size,
                new int[]{BrowserSurface.blend(color, Color.WHITE, 0.22f), color, BrowserSurface.darker(color, 0.5f)},
                new float[]{0f, 0.45f, 1f}, android.graphics.Shader.TileMode.CLAMP));
        c.drawRoundRect(r, rad, rad, p);
        p.setShader(new android.graphics.LinearGradient(0, 0, 0, size * 0.6f, 0x55FFFFFF, 0x00FFFFFF,
                android.graphics.Shader.TileMode.CLAMP));
        c.drawRoundRect(r, rad, rad, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.5f);
        p.setColor(0x55FFFFFF);
        c.drawRoundRect(r, rad, rad, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.WHITE);
        p.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        String letters = letters(name);
        p.setTextSize(letters.length() > 1 ? 52 : 64);
        p.setTextAlign(Paint.Align.CENTER);
        p.setShadowLayer(6, 0, 2, 0x66000000);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(letters, size / 2f, size / 2f - (fm.ascent + fm.descent) / 2f, p);
        return b;
    }

    static String letters(String name) {
        if (name == null || name.isEmpty()) return "?";
        return name.length() > 1 && name.endsWith("+") ? name.charAt(0) + "+" : name.substring(0, 1).toUpperCase();
    }
}
