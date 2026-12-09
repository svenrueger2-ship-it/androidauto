package de.parkkino;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Gespeicherte Einstellungen: letzte Seite, Desktop-Modus, Zoom, Werbung, Favoriten. */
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

    public boolean adSkip() { return sp.getBoolean("adSkip", true); }
    public void adSkip(boolean b) { sp.edit().putBoolean("adSkip", b).apply(); }

    public List<Fav> favorites() {
        List<Fav> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString("favs", "[]"));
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

    private void save(List<Fav> l) {
        JSONArray a = new JSONArray();
        try {
            for (Fav f : l) a.put(new JSONObject().put("t", f.title).put("u", f.url));
        } catch (Exception ignored) { }
        sp.edit().putString("favs", a.toString()).apply();
    }
}
