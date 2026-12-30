package de.parkkino;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Gespeicherte Einstellungen: Tabs, Verlauf, Weiterschauen, Darstellung, Favoriten. */
public final class Prefs {

    public static final class Fav {
        public final String title, url;
        Fav(String title, String url) { this.title = title; this.url = url; }
    }

    private final SharedPreferences sp;

    public Prefs(Context ctx) {
        sp = ctx.getApplicationContext().getSharedPreferences("parkkino", Context.MODE_PRIVATE);
    }

    public String lastUrl() { return sp.getString("lastUrl", null); }
    public void lastUrl(String u) { sp.edit().putString("lastUrl", u).apply(); }

    public boolean desktop() { return sp.getBoolean("desktop", false); }
    public void desktop(boolean b) { sp.edit().putBoolean("desktop", b).apply(); }

    public int zoom() { return sp.getInt("zoom", 100); }
    public void zoom(int z) { sp.edit().putInt("zoom", z).apply(); }

    /** Vollbild ist Standard; die Knöpfe erscheinen beim Antippen. */
    public boolean fullscreen() { return sp.getBoolean("vollbild", true); }
    public void fullscreen(boolean b) { sp.edit().putBoolean("vollbild", b).apply(); }

    /** Startbildschirm mit "Kino entsperren" beim Öffnen im Auto. */
    public boolean welcome() { return sp.getBoolean("welcome", true); }
    public void welcome(boolean b) { sp.edit().putBoolean("welcome", b).apply(); }

    public boolean adSkip() { return sp.getBoolean("adSkip", true); }
    public void adSkip(boolean b) { sp.edit().putBoolean("adSkip", b).apply(); }

    public boolean darkMode() { return sp.getBoolean("dark", true); }
    public void darkMode(boolean b) { sp.edit().putBoolean("dark", b).apply(); }

    public boolean normalize() { return sp.getBoolean("normalize", false); }
    public void normalize(boolean b) { sp.edit().putBoolean("normalize", b).apply(); }

    public boolean pauseOnDrive() { return sp.getBoolean("pauseOnDrive", false); }
    public void pauseOnDrive(boolean b) { sp.edit().putBoolean("pauseOnDrive", b).apply(); }

    public boolean autoNight() { return sp.getBoolean("autoNight", true); }
    public void autoNight(boolean b) { sp.edit().putBoolean("autoNight", b).apply(); }

    public boolean autoKino() { return sp.getBoolean("autoKino", true); }
    public void autoKino(boolean b) { sp.edit().putBoolean("autoKino", b).apply(); }

    public float speed() { return sp.getFloat("speed", 1f); }
    public void speed(float f) { sp.edit().putFloat("speed", f).apply(); }

    public boolean sponsorSkip() { return sp.getBoolean("sponsorSkip", true); }
    public void sponsorSkip(boolean b) { sp.edit().putBoolean("sponsorSkip", b).apply(); }

    public int lastSeenVersion() { return sp.getInt("lastSeenVersion", 0); }
    public void lastSeenVersion(int v) { sp.edit().putInt("lastSeenVersion", v).apply(); }

    public String crash() { return sp.getString("crash", null); }
    /** Synchron speichern – die App wird gleich beendet. */
    public void crash(String c) {
        if (c == null) sp.edit().remove("crash").commit();
        else sp.edit().putString("crash", c).commit();
    }

    public int notifiedCode() { return sp.getInt("notifiedCode", 0); }
    public void notifiedCode(int c) { sp.edit().putInt("notifiedCode", c).apply(); }

    // ---- 3.0: Untertitel, Klang, Weitermachen, Parkuhr ----

    /** Früherer Datensparmodus – nur noch, um ihn einmal zurückzusetzen. */
    public boolean dataSaver() { return sp.getBoolean("dataSaver", false); }
    public void dataSaver(boolean b) { sp.edit().putBoolean("dataSaver", b).apply(); }

    /** Untertitel: 0 = wie die Seite, 1 = groß, 2 = sehr groß. */
    public int captionSize() { return sp.getInt("captionSize", 1); }
    public void captionSize(int s) { sp.edit().putInt("captionSize", s).apply(); }

    /** Klang: 0 = normal, 1 = Sprache klar, 2 = mehr Bass, 3 = mehr Höhen. */
    public int eq() { return sp.getInt("eq", 0); }
    public void eq(int e) { sp.edit().putInt("eq", e).apply(); }

    /** Beim Verbinden mit dem Auto da weitermachen, wo zuletzt Ton lief. */
    public boolean autoResume() { return sp.getBoolean("autoResume", true); }
    public void autoResume(boolean b) { sp.edit().putBoolean("autoResume", b).apply(); }

    public boolean playingAtExit() { return sp.getBoolean("playingAtExit", false); }
    public void playingAtExit(boolean b) { sp.edit().putBoolean("playingAtExit", b).apply(); }


    /** Bei Anrufen pausieren und danach weiterspielen. */
    /** Fahrerkennung: 0 = Automatisch (GPS, sonst Tacho), 1 = nur GPS, 2 = nur Tacho. */
    public int lockSource() { return sp.getInt("lockSource", 0); }
    public void lockSource(int m) { sp.edit().putInt("lockSource", m).apply(); }

    /**
     * Tacho-Abgleich in Prozent: Tachos zeigen bauartbedingt mehr als das echte Tempo (Vorlauf).
     * Gilt nur für die Anzeige – nie für die Fahrsperre.
     */
    public int tachoPlus() { return sp.getInt("tachoPlus", 5); }
    public void tachoPlus(int p) { sp.edit().putInt("tachoPlus", Math.max(0, Math.min(10, p))).apply(); }

    public boolean callPause() { return sp.getBoolean("callPause", true); }
    public void callPause(boolean b) { sp.edit().putBoolean("callPause", b).apply(); }

    /** Ende der Parkzeit (Uhrzeit in ms), 0 = keine Parkuhr. */
    public long parkEnd() { return sp.getLong("parkEnd", 0); }
    public void parkEnd(long t) { sp.edit().putLong("parkEnd", t).apply(); }

    // ---- Warteschlange ("Später ansehen", max. 50) ----

    public List<Fav> queue() { return list("queue"); }

    public boolean inQueue(String url) {
        if (url == null) return false;
        for (Fav f : queue()) if (url.equals(f.url)) return true;
        return false;
    }

    public void addQueue(String title, String url) {
        if (url == null || inQueue(url)) return;
        List<Fav> l = queue();
        l.add(new Fav(title == null || title.isEmpty() ? url : title, url));
        while (l.size() > 50) l.remove(0);
        save("queue", l);
    }

    public void removeQueue(String url) {
        List<Fav> l = queue();
        l.removeIf(f -> f.url.equals(url));
        save("queue", l);
    }

    public void clearQueue() { sp.edit().remove("queue").apply(); }

    // ---- Podcasts (Name + RSS-Adresse) ----

    public List<Fav> podcasts() { return list("podcasts"); }

    public boolean hasPodcast(String feed) {
        if (feed == null) return false;
        for (Fav f : podcasts()) if (feed.equals(f.url)) return true;
        return false;
    }

    public void addPodcast(String name, String feed) {
        if (feed == null || hasPodcast(feed)) return;
        List<Fav> l = podcasts();
        l.add(0, new Fav(name == null || name.isEmpty() ? feed : name, feed));
        save("podcasts", l);
    }

    public void removePodcast(String feed) {
        List<Fav> l = podcasts();
        l.removeIf(f -> f.url.equals(feed));
        save("podcasts", l);
    }

    // ---- Sicherung: alle Einstellungen als JSON ----

    /** Diese Schlüssel gehören zum Gerät und werden nicht gesichert. */
    private static final java.util.Set<String> NO_BACKUP = new java.util.HashSet<>(java.util.Arrays.asList(
            "crash", "lastSeenVersion", "notifiedCode", "playingAtExit", "parkEnd", "dataSaver", "lastTrip"));

    public String exportJson() {
        JSONObject out = new JSONObject();
        try {
            out.put("app", "Park-Kino");
            out.put("format", 1);
            JSONObject v = new JSONObject();
            for (java.util.Map.Entry<String, ?> e : sp.getAll().entrySet()) {
                if (NO_BACKUP.contains(e.getKey()) || e.getValue() == null) continue;
                Object val = e.getValue();
                String type = val instanceof Boolean ? "b" : val instanceof Integer ? "i"
                        : val instanceof Long ? "l" : val instanceof Float ? "f" : val instanceof String ? "s" : null;
                if (type == null) continue;
                v.put(e.getKey(), new JSONObject().put("t", type).put("v", val));
            }
            out.put("values", v);
            return out.toString(2);
        } catch (Exception e) {
            return "{}";
        }
    }

    /** @return Anzahl übernommener Werte; -1 = keine Park-Kino-Sicherung */
    public int importJson(String json) {
        try {
            JSONObject in = new JSONObject(json);
            if (!"Park-Kino".equals(in.optString("app"))) return -1;
            JSONObject v = in.getJSONObject("values");
            SharedPreferences.Editor ed = sp.edit();
            int n = 0;
            java.util.Iterator<String> it = v.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (NO_BACKUP.contains(k)) continue;
                JSONObject e = v.optJSONObject(k);
                if (e == null) continue;
                switch (e.optString("t")) {
                    case "b": ed.putBoolean(k, e.getBoolean("v")); break;
                    case "i": ed.putInt(k, e.getInt("v")); break;
                    case "l": ed.putLong(k, e.getLong("v")); break;
                    case "f": ed.putFloat(k, (float) e.getDouble("v")); break;
                    case "s": ed.putString(k, e.getString("v")); break;
                    default: continue;
                }
                n++;
            }
            ed.commit();
            return n;
        } catch (Exception e) {
            return -1;
        }
    }

    // ---- Tabs ----

    public List<String> tabs() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString("tabs", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) { }
        return out;
    }

    public int tabIndex() { return sp.getInt("tabIndex", 0); }

    public void tabs(List<String> urls, int index) {
        JSONArray a = new JSONArray();
        for (String u : urls) a.put(u == null ? "" : u);
        sp.edit().putString("tabs", a.toString()).putInt("tabIndex", index).apply();
    }

    // ---- Weiterschauen: letzte Position je Video (max. 40) ----

    public double resumeTime(String key) {
        try {
            return new JSONObject(sp.getString("resume", "{}")).optDouble(key, 0);
        } catch (Exception e) {
            return 0;
        }
    }

    public void resumeTime(String key, double t) {
        try {
            JSONObject o = new JSONObject(sp.getString("resume", "{}"));
            o.remove(key);
            JSONObject n = new JSONObject();
            if (t > 0) n.put(key, t);
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext() && n.length() < 40) {
                String k = it.next();
                n.put(k, o.get(k));
            }
            sp.edit().putString("resume", n.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** Länge des Videos zur gemerkten Stelle (für den Fortschrittsbalken im Kino-Home). */
    public double resumeLength(String key) {
        try {
            return new JSONObject(sp.getString("resumeLen", "{}")).optDouble(key, 0);
        } catch (Exception e) {
            return 0;
        }
    }

    public void resumeLength(String key, double len) {
        try {
            JSONObject o = new JSONObject(sp.getString("resumeLen", "{}"));
            if (o.optDouble(key, -1) == len) return;
            o.remove(key);
            JSONObject n = new JSONObject();
            if (len > 0) n.put(key, len);
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext() && n.length() < 40) {
                String k = it.next();
                n.put(k, o.get(k));
            }
            sp.edit().putString("resumeLen", n.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** Titelbild der zuletzt gesehenen Seite (für das große Bild im Kino-Home). */
    public String lastCoverFor(String pageUrl) {
        String v = sp.getString("lastCover", null);
        if (v == null || pageUrl == null) return null;
        int i = v.indexOf('\n');
        return i > 0 && v.substring(0, i).equals(pageUrl) ? v.substring(i + 1) : null;
    }

    public void lastCover(String pageUrl, String cover) {
        String v = pageUrl + "\n" + cover;
        if (!v.equals(sp.getString("lastCover", null))) sp.edit().putString("lastCover", v).apply();
    }

    // ---- Letzte Fahrt (Strecke, Dauer, Ø, max – fürs Kino-Home und die Handy-App) ----

    public String lastTrip() { return sp.getString("lastTrip", null); }
    public void lastTrip(String json) { sp.edit().putString("lastTrip", json).apply(); }

    // ---- Verlauf (max. 40) ----

    public List<Fav> history() { return list("history"); }

    public void addHistory(String title, String url) {
        if (url == null) return;
        List<Fav> l = history();
        l.removeIf(f -> f.url.equals(url));
        l.add(0, new Fav(title == null || title.isEmpty() ? url : title, url));
        while (l.size() > 40) l.remove(l.size() - 1);
        save("history", l);
    }

    public void clearHistory() { sp.edit().remove("history").apply(); }

    // ---- Favoriten ----

    public List<Fav> favorites() { return list("favs"); }

    public void moveFavorite(int index, int dir) {
        List<Fav> l = favorites();
        int j = index + dir;
        if (index < 0 || index >= l.size() || j < 0 || j >= l.size()) return;
        Fav f = l.remove(index);
        l.add(j, f);
        save(l);
    }

    private List<Fav> list(String key) {
        List<Fav> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString(key, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Fav(o.optString("t"), o.optString("u")));
            }
        } catch (Exception ignored) { }
        return out;
    }

    public boolean isFavorite(String url) {
        if (url == null) return false;
        for (Fav f : favorites()) if (url.equals(f.url)) return true;
        return false;
    }

    public void addFavorite(String title, String url) {
        if (url == null || isFavorite(url)) return;
        List<Fav> l = favorites();
        l.add(0, new Fav(title == null || title.isEmpty() ? url : title, url));
        save(l);
    }

    public void removeFavorite(String url) {
        List<Fav> l = favorites();
        l.removeIf(f -> f.url.equals(url));
        save(l);
    }

    private void save(List<Fav> l) { save("favs", l); }

    private void save(String key, List<Fav> l) {
        JSONArray a = new JSONArray();
        try {
            for (Fav f : l) a.put(new JSONObject().put("t", f.title).put("u", f.url));
        } catch (Exception ignored) { }
        sp.edit().putString(key, a.toString()).apply();
    }
}
