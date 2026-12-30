package de.parkkino;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlarmManager;
import android.app.Application;
import android.app.NotificationManager;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

import java.util.ArrayList;
import java.util.List;

/** Einstellungen, Sicherung, Parkuhr und die Handy-App in echter Android-Umgebung. */
@RunWith(RobolectricTestRunner.class)
public class AppTest {

    private Application app;
    private Prefs p;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        p = new Prefs(app);
    }

    @Test
    public void warteschlange() {
        p.addQueue("A", "https://a");
        p.addQueue("B", "https://b");
        p.addQueue("A doppelt", "https://a");
        assertEquals(2, p.queue().size());
        assertEquals("A", p.queue().get(0).title);
        assertTrue(p.inQueue("https://b"));
        p.removeQueue("https://a");
        assertEquals("B", p.queue().get(0).title);
        for (int i = 0; i < 60; i++) p.addQueue("x" + i, "https://x/" + i);
        assertEquals("höchstens 50", 50, p.queue().size());
        assertEquals("älteste fallen raus", "https://x/10", p.queue().get(0).url);
        p.clearQueue();
        assertTrue(p.queue().isEmpty());
    }

    @Test
    public void podcastsAbo() {
        p.addPodcast("Show", "https://feed");
        p.addPodcast("Show", "https://feed");
        assertEquals(1, p.podcasts().size());
        assertTrue(p.hasPodcast("https://feed"));
        p.removePodcast("https://feed");
        assertFalse(p.hasPodcast("https://feed"));
    }

    @Test
    public void sicherungHinUndZurueck() {
        p.addFavorite("Fav", "https://fav");
        p.addPodcast("Pod", "https://pod");
        p.zoom(130);
        p.speed(1.5f);
        p.eq(2);
        p.dataSaver(true);
        p.crash("Absturz");
        p.parkEnd(123);
        String json = p.exportJson();
        assertFalse("Absturz gehört nicht in die Sicherung", json.contains("Absturz"));

        app.getSharedPreferences("parkkino", 0).edit().clear().commit();
        Prefs q = new Prefs(app);
        assertEquals(5, q.importJson(json));
        assertTrue(q.isFavorite("https://fav"));
        assertTrue(q.hasPodcast("https://pod"));
        assertEquals(130, q.zoom());
        assertEquals(1.5f, q.speed(), 0.001);
        assertEquals(2, q.eq());
        assertFalse("Datensparmodus gibt es nicht mehr", q.dataSaver());
        assertEquals(0, q.parkEnd());
        assertNull(q.crash());
        assertEquals(-1, q.importJson("{\"app\":\"Fremd\"}"));
        assertEquals(-1, q.importJson("kein json"));
    }

    @Test
    public void weiterschauenBehaeltNur40() {
        for (int i = 0; i < 45; i++) p.resumeTime("k" + i, 100 + i);
        assertEquals(144, p.resumeTime("k44"), 0.01);
        assertEquals("älteste vergessen", 0, p.resumeTime("k0"), 0.01);
    }

    @Test
    public void parkuhr() {
        AlarmManager am = app.getSystemService(AlarmManager.class);
        ParkTimer.set(app, 60);
        long left = ParkTimer.left(app);
        assertTrue(left > 59 * 60_000L && left <= 60 * 60_000L);
        assertEquals("noch 1:00 Std.", ParkTimer.text(app));
        assertEquals("Erinnerung + Ablauf", 2, shadowOf(am).getScheduledAlarms().size());
        NotificationManager nm = app.getSystemService(NotificationManager.class);
        assertEquals("Countdown sichtbar", 1, shadowOf(nm).getAllNotifications().size());

        new ParkTimer().onReceive(app, new Intent(ParkTimer.ACTION_WARN));
        assertEquals("Parkzeit endet in 10 Minuten",
                shadowOf(nm).getAllNotifications().get(0).extras.getString("android.title"));

        p.parkEnd(System.currentTimeMillis() - 1000);              // Zeit ist um
        new ParkTimer().onReceive(app, new Intent(ParkTimer.ACTION_END));
        assertEquals("bleibt sichtbar", "abgelaufen", ParkTimer.text(app));
        assertEquals("Parkzeit abgelaufen",
                shadowOf(nm).getAllNotifications().get(0).extras.getString("android.title"));
        p.parkEnd(System.currentTimeMillis() - 31 * 60_000L);      // lange her → aus
        assertNull(ParkTimer.text(app));
        assertEquals(0, p.parkEnd());

        ParkTimer.set(app, 30);
        new ParkTimer().onReceive(app, new Intent(ParkTimer.ACTION_CANCEL));
        assertEquals(0, p.parkEnd());
        assertEquals(0, shadowOf(am).getScheduledAlarms().size());
        assertEquals(0, shadowOf(nm).getAllNotifications().size());

        // Nach Neustart wieder stellen
        p.parkEnd(System.currentTimeMillis() + 3_600_000);
        new ParkTimer().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
        assertEquals(2, shadowOf(am).getScheduledAlarms().size());
        // Abgelaufene Parkuhr nach Neustart nicht wecken
        ParkTimer.set(app, 0);
        p.parkEnd(System.currentTimeMillis() - 1000);
        new ParkTimer().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
        assertEquals(0, shadowOf(am).getScheduledAlarms().size());
    }

    private static void buttons(View v, List<Button> out) {
        if (v instanceof Button) out.add((Button) v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) buttons(g.getChildAt(i), out);
        }
    }

    @Test
    public void handyAppStartetUndKnoepfeGehen() {
        p.addFavorite("Fav", "https://fav");
        p.addPodcast("Pod", "https://pod");
        ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity a = c.get();
        shadowOf(Looper.getMainLooper()).idle();
        List<Button> all = new ArrayList<>();
        buttons(a.getWindow().getDecorView(), all);
        assertTrue("viele Knöpfe", all.size() > 15);
        Button oneHour = null;
        for (Button b : all) if ("1 Std".contentEquals(b.getText())) oneHour = b;
        assertNotNull(oneHour);
        oneHour.performClick();
        assertEquals("noch 1:00 Std.", ParkTimer.text(app));
        // Alle harmlosen Knöpfe einmal drücken (kein Absturz)
        for (Button b : all) {
            String t = b.getText().toString();
            if (t.equals("Freischalten") || t.equals("Spiegeln starten") || t.contains("Aktualisieren")) continue;
            if (b.isEnabled()) b.performClick();
            shadowOf(Looper.getMainLooper()).idle();
        }
        c.pause().stop().destroy();
    }
}
